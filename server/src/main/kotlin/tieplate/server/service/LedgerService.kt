package tieplate.server.service

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import tieplate.core.api.PushResult
import tieplate.core.api.Receipt
import tieplate.core.api.StoredRecord
import tieplate.core.ledger.CanonicalJson
import tieplate.core.ledger.ChainVerification
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Ledger
import tieplate.core.ledger.LedgerEntry
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.record.InspectionPayload
import tieplate.core.record.RecordKind
import tieplate.server.db.BadRequestException
import tieplate.server.db.ConflictException
import tieplate.server.db.Db
import tieplate.server.db.ForbiddenException
import tieplate.server.db.Jsonb
import tieplate.server.db.Keys
import tieplate.server.db.Tx
import tieplate.server.db.User
import tieplate.server.db.instant
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@Serializable
data class LedgerReport(
    val chain: ChainVerification,
    val signaturesChecked: Int,
    val signatureProblems: List<String>,
    val deviceChainProblems: List<String>,
) {
    val ok: Boolean get() = chain.ok && signatureProblems.isEmpty() && deviceChainProblems.isEmpty()
}

/**
 * Accepts signed records into the append-only ledger. Each record is verified
 * (hashes, signature, author, device chain, references) before it is linked
 * into the railroad's hash chain, all in one transaction.
 */
class LedgerService(
    private val db: Db,
    private val clock: Clock,
) {
    fun push(
        user: User,
        records: List<SignedRecord>,
    ): PushResult {
        val receipts = ArrayList<Receipt>()
        for (r in records) {
            try {
                receipts += ingest(user, r)
            } catch (e: ConflictException) {
                return PushResult(receipts, e.message, r.recordId)
            } catch (e: BadRequestException) {
                return PushResult(receipts, e.message, r.recordId)
            } catch (e: ForbiddenException) {
                return PushResult(receipts, e.message, r.recordId)
            }
        }
        return PushResult(receipts)
    }

    fun ingest(
        user: User,
        r: SignedRecord,
        receivedAt: Instant = clock.instant(),
    ): Receipt =
        db.tx {
            if (r.authorId != user.id.toString()) throw ForbiddenException("Records can only be uploaded by their author")
            if (r.railroadId != user.railroadId.toString()) throw ForbiddenException("Record belongs to another railroad")
            val recordUuid = runCatching { UUID.fromString(r.recordId) }.getOrElse { throw BadRequestException("Record id must be a UUID") }

            // Idempotent retries: the same record again returns its original receipt.
            one("SELECT seq, entry_hash, received_at, canonical FROM ledger WHERE record_id = ?", recordUuid) {
                Triple(it.getLong(1), it.getString(2), it.instant("received_at")) to it.getString(4)
            }?.let { (pos, canonical) ->
                // A duplicate must be the stored record byte for byte, not merely claim its hash.
                val incoming = runCatching { CanonicalJson.encode(Records.toJson(r)) }.getOrNull()
                if (incoming != canonical) throw ConflictException("A different record with id ${r.recordId} is already stored")
                return@tx Receipt(r.recordId, pos.first, pos.second, Records.timestamp(pos.third), duplicate = true)
            }

            val key = Keys.find(this, r.keyId) ?: throw BadRequestException("Signing key ${r.keyId} is not registered")
            if (key.userId != user.id) throw ForbiddenException("Signing key ${r.keyId} belongs to another user")
            if (key.deviceId != r.deviceId) throw BadRequestException("Signing key ${r.keyId} is registered to another device")
            val signedAt = runCatching { Instant.parse(r.signedAt) }.getOrElse { throw BadRequestException("signedAt is not an ISO instant") }
            if (key.revokedAt != null && !signedAt.isBefore(key.revokedAt)) throw ForbiddenException("Signing key ${r.keyId} was revoked")
            if (signedAt.isAfter(receivedAt.plus(Duration.ofMinutes(10)))) throw BadRequestException("Record is signed in the future")

            val check = Records.verify(r, key.publicKey)
            if (!check.ok) throw BadRequestException("Record ${r.recordId} failed verification: ${check.problems.joinToString("; ")}")

            // The device's own chain must continue without gaps.
            val last =
                one("SELECT device_seq, record_hash FROM ledger WHERE device_id = ? ORDER BY device_seq DESC LIMIT 1", r.deviceId) {
                    it.getLong(1) to it.getString(2)
                }
            val expectedSeq = (last?.first ?: 0) + 1
            val expectedPrev = last?.second ?: Hashing.GENESIS
            if (r.deviceSeq != expectedSeq) throw ConflictException("Out of order: device ${r.deviceId} must send record $expectedSeq next")
            if (r.prevDeviceHash != expectedPrev) throw ConflictException("Record does not link to the previous record from this device")

            val warnings = validateAndWarn(this, user, r)

            // Serialize appends per railroad and link into the chain.
            query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", user.railroadId.toString()) { }
            val prev =
                one(
                    "SELECT seq, record_id, record_hash, prev_entry_hash, received_at, entry_hash FROM ledger WHERE railroad_id = ? ORDER BY seq DESC LIMIT 1",
                    user.railroadId,
                ) {
                    LedgerEntry(
                        it.getLong(1),
                        it.getString(2),
                        it.getString(3),
                        it.getString(4),
                        Records.timestamp(it.instant("received_at")),
                        it.getString(6),
                    )
                }
            val entry = Ledger.next(prev, r.recordId, r.recordHash, Records.timestamp(receivedAt))
            update(
                """INSERT INTO ledger (seq, railroad_id, record_id, kind, author_id, key_id, device_id, device_seq, record_hash,
                   envelope, canonical, signed_at, received_at, prev_entry_hash, entry_hash)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                entry.seq,
                user.railroadId,
                recordUuid,
                r.kind.name,
                user.id,
                r.keyId,
                r.deviceId,
                r.deviceSeq,
                r.recordHash,
                Jsonb(Records.json.encodeToString(r)),
                CanonicalJson.encode(Records.toJson(r)),
                signedAt,
                Instant.parse(entry.receivedAt),
                entry.prevEntryHash,
                entry.entryHash,
            )
            Projections.write(this, r, Instant.parse(entry.receivedAt))
            Receipt(r.recordId, entry.seq, entry.entryHash, entry.receivedAt, warnings = warnings)
        }

    private fun validateAndWarn(
        tx: Tx,
        user: User,
        r: SignedRecord,
    ): List<String> =
        when (r.kind) {
            RecordKind.INSPECTION -> {
                val p = runCatching { Records.inspectionOf(r) }.getOrElse { throw BadRequestException("Inspection payload is invalid: ${it.message}") }
                if (p.inspector.userId != user.id.toString()) throw BadRequestException("The inspector must be the record's author")
                if (p.railroadId != r.railroadId) throw BadRequestException("Payload railroad differs from the record")
                val known = tx.query("SELECT id FROM track_segment WHERE railroad_id = ? AND id = ANY(?)", user.railroadId, p.segmentIds) { it.getString(1) }
                val missing = p.segmentIds - known.toSet()
                if (missing.isNotEmpty()) throw BadRequestException("Unknown segments: ${missing.joinToString()}")
                tx.one("SELECT 1 FROM line WHERE id = ? AND railroad_id = ?", p.lineId, user.railroadId) { 1 }
                    ?: throw BadRequestException("Unknown line ${p.lineId}")
                Compliance.notes(r, p)
            }

            RecordKind.AMENDMENT -> {
                val a = runCatching { Records.amendmentOf(r) }.getOrElse { throw BadRequestException("Amendment payload is invalid: ${it.message}") }
                if (a.author.userId != user.id.toString()) throw BadRequestException("The amendment author must be the record's author")
                if (a.reason.isBlank()) throw BadRequestException("An amendment needs a reason")
                val target =
                    tx.one("SELECT record_hash FROM ledger WHERE record_id = ? AND railroad_id = ?", UUID.fromString(a.amendsRecordId), user.railroadId) {
                        it.getString(1)
                    } ?: throw BadRequestException("Amended record ${a.amendsRecordId} is not stored")
                if (target != a.amendsRecordHash) throw BadRequestException("Amendment refers to a different version of ${a.amendsRecordId}")
                emptyList()
            }

            RecordKind.REMEDIATION -> {
                val m = runCatching { Records.remediationOf(r) }.getOrElse { throw BadRequestException("Remediation payload is invalid: ${it.message}") }
                if (m.author.userId != user.id.toString()) throw BadRequestException("The remediation author must be the record's author")
                tx.one("SELECT 1 FROM deviation WHERE id = ? AND record_id = ?", UUID.fromString(m.deviationId), UUID.fromString(m.inspectionRecordId)) { 1 }
                    ?: throw BadRequestException("Deviation ${m.deviationId} is not stored")
                if (tx.one("SELECT 1 FROM remediation WHERE deviation_id = ?", UUID.fromString(m.deviationId)) { 1 } != null) {
                    throw ConflictException("Deviation ${m.deviationId} is already closed")
                }
                emptyList()
            }
        }

    fun recordsAfter(
        railroadId: UUID,
        afterSeq: Long,
        limit: Int,
    ): List<StoredRecord> =
        db.tx {
            query(
                "SELECT seq, received_at, entry_hash, prev_entry_hash, canonical FROM ledger WHERE railroad_id = ? AND seq > ? ORDER BY seq LIMIT ?",
                railroadId,
                afterSeq,
                limit.coerceIn(1, 2000),
            ) { stored(it) }
        }

    fun all(railroadId: UUID): List<StoredRecord> =
        db.tx {
            query("SELECT seq, received_at, entry_hash, prev_entry_hash, canonical FROM ledger WHERE railroad_id = ? ORDER BY seq", railroadId) { stored(it) }
        }

    fun get(
        railroadId: UUID,
        recordId: UUID,
    ): StoredRecord? =
        db.tx {
            one("SELECT seq, received_at, entry_hash, prev_entry_hash, canonical FROM ledger WHERE railroad_id = ? AND record_id = ?", railroadId, recordId) {
                stored(it)
            }
        }

    /** Recomputes the hash chain, every record hash and every signature. */
    fun verify(railroadId: UUID): LedgerReport {
        val (entries, keys) =
            db.tx {
                query(
                    "SELECT seq, record_id, record_hash, prev_entry_hash, received_at, entry_hash, canonical FROM ledger WHERE railroad_id = ? ORDER BY seq",
                    railroadId,
                ) {
                    LedgerEntry(
                        it.getLong(1),
                        it.getString(2),
                        it.getString(3),
                        it.getString(4),
                        Records.timestamp(it.instant("received_at")),
                        it.getString(6),
                    ) to
                        Records.json.decodeFromString(SignedRecord.serializer(), it.getString("canonical"))
                } to Keys.all(this)
            }
        val recomputed = entries.associate { (e, r) -> e.recordId to Records.recordHash(r) }
        val chain = Ledger.verify(entries.map { it.first }, recomputed)
        val sigProblems =
            entries.mapNotNull { (e, r) ->
                val c = Records.verify(r, keys[r.keyId])
                if (c.ok) null else "Entry ${e.seq} (${r.recordId}): ${c.problems.joinToString("; ")}"
            }
        val deviceProblems = entries.map { it.second }.groupBy { it.deviceId }.flatMap { (_, recs) -> Records.verifyDeviceChain(recs) }
        return LedgerReport(chain, entries.size, sigProblems, deviceProblems)
    }

    private fun stored(rs: java.sql.ResultSet) =
        StoredRecord(
            rs.getLong("seq"),
            Records.timestamp(rs.instant("received_at")),
            rs.getString("entry_hash"),
            rs.getString("prev_entry_hash"),
            Records.json.decodeFromString(SignedRecord.serializer(), rs.getString("canonical")),
        )
}

/** Notes on 213.241 timing that exports and receipts report. */
object Compliance {
    const val STORAGE_WINDOW_HOURS: Long = 72

    fun notes(
        r: SignedRecord,
        p: InspectionPayload,
    ): List<String> {
        val out = ArrayList<String>()
        val completed = Instant.parse(p.completedAt)
        val signed = Instant.parse(r.signedAt)
        if (Duration.between(completed, signed).toHours() >= STORAGE_WINDOW_HOURS) {
            out += "Electronic storage began more than 72 hours after the inspection was completed (213.241(j)(5))."
        }
        val zone = runCatching { ZoneId.of(p.timezone) }.getOrDefault(ZoneId.of("UTC"))
        if (signed.atZone(zone).toLocalDate().toString() != p.date) {
            out += "Signed on ${signed.atZone(zone).toLocalDate()}, not on the inspection day ${p.date} (213.241(b))."
        }
        return out
    }
}

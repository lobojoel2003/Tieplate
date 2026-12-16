package tieplate.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tieplate.app.domain.InspectionDraft
import tieplate.core.ledger.CanonicalJson
import tieplate.core.ledger.DeviceChain
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.part213.TrackClass
import tieplate.core.record.AmendmentChange
import tieplate.core.record.AmendmentPayload
import tieplate.core.record.Person
import tieplate.core.record.PhotoRef
import tieplate.core.record.RecordKind
import tieplate.core.record.ReferenceData
import tieplate.core.record.RemediationPayload
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** A record on this device and, once uploaded, the server's receipt. */
data class LocalRecord(
    val record: SignedRecord,
    val origin: String,
    val receipt: ReceiptEntity?,
)

/**
 * Everything the app stores. Signing happens here: a draft becomes a sealed
 * record and is written to SQLite in the same transaction that advances the
 * device's record chain. That local write is the start of electronic storage
 * under 213.241(j)(5), so it happens the moment the inspector signs, with or
 * without a network.
 */
class Repository(
    private val db: TieplateDatabase,
    private val keys: KeyVault,
    private val settings: Settings,
    private val photoDir: File,
    private val clock: Clock,
    private val appVersion: String,
) {
    private val dao = db.dao()
    private val json = Records.json

    val reference: Flow<ReferenceData?> = dao.reference().map { e -> e?.let { json.decodeFromString(ReferenceData.serializer(), it.json) } }

    val records: Flow<List<LocalRecord>> =
        dao.records().map { list ->
            list.map { LocalRecord(json.decodeFromString(SignedRecord.serializer(), it.json), it.origin, null) }
        }

    val receipts: Flow<Map<String, ReceiptEntity>> = dao.receipts().map { l -> l.associateBy { it.recordId } }

    val draft: Flow<InspectionDraft?> = dao.draft().map { d -> d?.let { json.decodeFromString(InspectionDraft.serializer(), it.json) } }

    val pendingCount: Flow<Int> = dao.pendingCount()
    val oldestPending: Flow<String?> = dao.oldestPending()

    suspend fun saveReference(ref: ReferenceData) {
        dao.saveReference(ReferenceEntity(json = json.encodeToString(ReferenceData.serializer(), ref), fetchedAt = clock.millis()))
    }

    suspend fun saveDraft(d: InspectionDraft) = dao.saveDraft(DraftEntity(d.id, json.encodeToString(InspectionDraft.serializer(), d), clock.millis()))

    suspend fun discardDraft(id: String) = dao.deleteDraft(id)

    /** Stores a photo under its SHA-256 so the record can commit to its exact bytes. */
    suspend fun addPhoto(
        file: File,
        mime: String = "image/jpeg",
    ): PhotoRef {
        val bytes = file.readBytes()
        val sha = Hashing.sha256Hex(bytes)
        photoDir.mkdirs()
        val dest = File(photoDir, "$sha.jpg")
        if (!dest.exists()) file.copyTo(dest)
        file.delete()
        val captured = Records.timestamp(clock.instant())
        dao.savePhoto(PhotoEntity(sha, dest.absolutePath, mime, bytes.size.toLong(), captured))
        return PhotoRef(sha, mime, bytes.size.toLong(), captured)
    }

    fun photoFile(sha: String): File = File(photoDir, "$sha.jpg")

    private fun person(s: Session) = Person(s.userId, s.displayName, s.qualification)

    /** Seals [payload] as the next record in this device's chain and stores it. */
    private suspend fun seal(
        kind: RecordKind,
        recordId: String,
        s: Session,
        payload: kotlinx.serialization.json.JsonObject,
    ): SignedRecord =
        db.withTransaction {
            val deviceId = settings.deviceId
            val chain = dao.chain(deviceId)?.let { DeviceChain(it.deviceId, it.lastSeq, it.lastHash) } ?: DeviceChain(deviceId)
            val (rec, next) = Records.seal(kind, recordId, s.railroadId, person(s), keys.signingKey(), chain, payload, clock.instant())
            dao.insertRecord(rec.toEntity("LOCAL"))
            dao.saveChain(ChainEntity(next.deviceId, next.lastSeq, next.lastHash))
            rec
        }

    suspend fun signInspection(
        s: Session,
        ref: ReferenceData,
        draft: InspectionDraft,
    ): SignedRecord {
        val zone = ZoneId.of(ref.railroad.timezone)
        val now = clock.instant()
        val started = runCatching { Instant.parse(draft.startedAt) }.getOrDefault(now)
        val date = started.atZone(zone).toLocalDate().toString()
        val payload = draft.toPayload(ref, person(s), date, Records.timestamp(now), appVersion)
        val rec = seal(RecordKind.INSPECTION, draft.id, s, Records.inspection(payload))
        dao.deleteDraft(draft.id)
        return rec
    }

    suspend fun signAmendment(
        s: Session,
        target: SignedRecord,
        reason: String,
        changes: List<AmendmentChange>,
    ): SignedRecord {
        val p =
            AmendmentPayload(
                UUID.randomUUID().toString(),
                target.recordId,
                target.recordHash,
                reason.trim(),
                changes,
                Records.timestamp(clock.instant()),
                person(s),
            )
        return seal(RecordKind.AMENDMENT, p.id, s, Records.amendment(p))
    }

    suspend fun signRemediation(
        s: Session,
        ref: ReferenceData,
        inspection: SignedRecord,
        deviationId: String,
        action: String,
        restores: TrackClass?,
        photos: List<PhotoRef> = emptyList(),
    ): SignedRecord {
        val dev = Records.inspectionOf(inspection).deviations.first { it.id == deviationId }
        val p =
            RemediationPayload(
                UUID.randomUUID().toString(),
                inspection.recordId,
                dev.id,
                dev.code,
                dev.milepost,
                action.trim(),
                LocalDate.now(clock.withZone(ZoneId.of(ref.railroad.timezone))).toString(),
                restores,
                person(s),
                photos,
            )
        return seal(RecordKind.REMEDIATION, p.id, s, Records.remediation(p))
    }

    /** Stores records pulled from the server. Records already on the device are left as they are. */
    suspend fun storeFromServer(recs: List<tieplate.core.api.StoredRecord>) =
        db.withTransaction {
            for (s in recs) {
                dao.insertRecordIfAbsent(s.record.toEntity("SERVER"))
                dao.saveReceipt(ReceiptEntity(s.record.recordId, s.seq, s.entryHash, s.receivedAt, ""))
            }
        }

    suspend fun storeDemo(recs: List<SignedRecord>) =
        db.withTransaction {
            recs.forEach { dao.insertRecordIfAbsent(it.toEntity("DEMO")) }
        }

    suspend fun pendingUploads(): List<SignedRecord> = dao.pendingUploads().map { json.decodeFromString(SignedRecord.serializer(), it.json) }

    suspend fun saveReceipt(r: tieplate.core.api.Receipt) =
        dao.saveReceipt(ReceiptEntity(r.recordId, r.seq, r.entryHash, r.receivedAt, r.warnings.joinToString("\n")))

    suspend fun photosToUpload() = dao.photosToUpload()

    suspend fun markPhotoUploaded(sha: String) = dao.markPhotoUploaded(sha)

    private fun SignedRecord.toEntity(origin: String) =
        RecordEntity(
            recordId,
            kind.name,
            deviceId,
            deviceSeq,
            signedAt,
            recordHash,
            CanonicalJson.encode(Records.toJson(this)),
            origin,
            clock.millis(),
        )
}

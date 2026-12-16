package tieplate.core.ledger

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import tieplate.core.record.AmendmentPayload
import tieplate.core.record.InspectionPayload
import tieplate.core.record.Person
import tieplate.core.record.RecordKind
import tieplate.core.record.RemediationPayload
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A completed record, sealed on the device that created it.
 *
 * - [payloadHash] is SHA-256 over the canonical JSON of [payload].
 * - [recordHash] is SHA-256 over the canonical JSON of the header (every field
 *   here except [recordHash] and [signature]).
 * - [signature] is the author's Ed25519 signature over `tieplate:record:v1:` + [recordHash].
 * - [prevDeviceHash] links to the previous record sealed on the same device, so
 *   a record removed from a device before upload leaves a visible gap.
 */
@Serializable
public data class SignedRecord(
    val schema: Int = SCHEMA,
    val recordId: String,
    val kind: RecordKind,
    val railroadId: String,
    val authorId: String,
    val authorName: String,
    val keyId: String,
    val deviceId: String,
    val deviceSeq: Long,
    val prevDeviceHash: String,
    val signedAt: String,
    val payload: JsonObject,
    val payloadHash: String,
    val recordHash: String,
    val signature: String,
) {
    public companion object {
        public const val SCHEMA: Int = 1
        public const val SIGNATURE_CONTEXT: String = "tieplate:record:v1:"
    }
}

/** Where a device's own chain of records stands. */
@Serializable
public data class DeviceChain(
    val deviceId: String,
    val lastSeq: Long = 0,
    val lastHash: String = Hashing.GENESIS,
)

/** The outcome of checking one record. */
@Serializable
public data class RecordCheck(
    val recordId: String,
    val ok: Boolean,
    val problems: List<String>,
)

public object Records {
    /** JSON settings for record payloads: defaults written out, nulls left out, unknown keys tolerated. */
    public val json: Json =
        Json {
            encodeDefaults = true
            explicitNulls = false
            ignoreUnknownKeys = true
        }

    public fun inspection(payload: InspectionPayload): JsonObject = json.encodeToJsonElement(payload).jsonObject

    public fun amendment(payload: AmendmentPayload): JsonObject = json.encodeToJsonElement(payload).jsonObject

    public fun remediation(payload: RemediationPayload): JsonObject = json.encodeToJsonElement(payload).jsonObject

    public fun inspectionOf(r: SignedRecord): InspectionPayload = json.decodeFromJsonElement(r.payload)

    public fun amendmentOf(r: SignedRecord): AmendmentPayload = json.decodeFromJsonElement(r.payload)

    public fun remediationOf(r: SignedRecord): RemediationPayload = json.decodeFromJsonElement(r.payload)

    /** Timestamps in records are UTC instants at millisecond precision. */
    public fun timestamp(instant: Instant): String = instant.truncatedTo(ChronoUnit.MILLIS).toString()

    public fun payloadHash(payload: JsonObject): String = Hashing.sha256Hex(CanonicalJson.encodeToBytes(payload))

    public fun header(r: SignedRecord): JsonObject =
        buildJsonObject {
            put("schema", r.schema)
            put("recordId", r.recordId)
            put("kind", r.kind.name)
            put("railroadId", r.railroadId)
            put("authorId", r.authorId)
            put("authorName", r.authorName)
            put("keyId", r.keyId)
            put("deviceId", r.deviceId)
            put("deviceSeq", r.deviceSeq)
            put("prevDeviceHash", r.prevDeviceHash)
            put("signedAt", r.signedAt)
            put("payloadHash", r.payloadHash)
        }

    public fun recordHash(r: SignedRecord): String = Hashing.sha256Hex(CanonicalJson.encodeToBytes(header(r)))

    public fun signingMessage(recordHash: String): ByteArray = (SignedRecord.SIGNATURE_CONTEXT + recordHash).toByteArray(Charsets.UTF_8)

    /**
     * Seals [payload] as the next record in [chain]. Returns the record and the
     * chain position to store for the next seal.
     */
    public fun seal(
        kind: RecordKind,
        recordId: String,
        railroadId: String,
        author: Person,
        key: SigningKey,
        chain: DeviceChain,
        payload: JsonObject,
        signedAt: Instant,
    ): Pair<SignedRecord, DeviceChain> {
        val unsigned =
            SignedRecord(
                recordId = recordId,
                kind = kind,
                railroadId = railroadId,
                authorId = author.userId,
                authorName = author.name,
                keyId = key.keyId,
                deviceId = chain.deviceId,
                deviceSeq = chain.lastSeq + 1,
                prevDeviceHash = chain.lastHash,
                signedAt = timestamp(signedAt),
                payload = payload,
                payloadHash = payloadHash(payload),
                recordHash = "",
                signature = "",
            )
        val hash = recordHash(unsigned)
        val sig = Ed25519.encode(key.sign(signingMessage(hash)))
        val sealed = unsigned.copy(recordHash = hash, signature = sig)
        return sealed to DeviceChain(chain.deviceId, sealed.deviceSeq, hash)
    }

    /** Checks hashes and the signature of one record against the author's [publicKey]. */
    public fun verify(
        r: SignedRecord,
        publicKey: ByteArray?,
    ): RecordCheck {
        val problems = ArrayList<String>()
        if (r.schema != SignedRecord.SCHEMA) problems += "Unknown schema ${r.schema}"
        val ph =
            runCatching { payloadHash(r.payload) }.getOrElse {
                problems += "Payload is not canonical JSON: ${it.message}"
                null
            }
        if (ph != null && ph != r.payloadHash) problems += "Payload hash does not match payload"
        val rh = runCatching { recordHash(r) }.getOrNull()
        if (rh != r.recordHash) problems += "Record hash does not match header"
        if (!Hashing.isSha256Hex(r.prevDeviceHash)) problems += "Previous device hash is malformed"
        when {
            publicKey == null -> {
                problems += "Signing key ${r.keyId} is not registered"
            }

            Ed25519.keyId(publicKey) != r.keyId -> {
                problems += "Key id does not match the public key"
            }

            else -> {
                val sig = runCatching { Ed25519.decode(r.signature) }.getOrNull()
                if (sig == null || !Ed25519.verify(publicKey, signingMessage(r.recordHash), sig)) {
                    problems += "Signature does not verify"
                }
            }
        }
        val payloadId = (r.payload["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (payloadId != null && payloadId != r.recordId) problems += "Payload id differs from record id"
        return RecordCheck(r.recordId, problems.isEmpty(), problems)
    }

    /**
     * Checks that [records] from one device form an unbroken chain starting at
     * [from]: sequence numbers step by one and each links to the previous hash.
     */
    public fun verifyDeviceChain(
        records: List<SignedRecord>,
        from: DeviceChain? = null,
    ): List<String> {
        val problems = ArrayList<String>()
        var prevSeq = from?.lastSeq
        var prevHash = from?.lastHash
        for (r in records.sortedBy { it.deviceSeq }) {
            if (prevSeq == null) {
                if (r.deviceSeq == 1L && r.prevDeviceHash != Hashing.GENESIS) {
                    problems += "Record ${r.recordId} is the first from ${r.deviceId} but does not link to genesis"
                }
            } else {
                if (r.deviceSeq != prevSeq + 1) problems += "Gap before ${r.recordId}: sequence ${prevSeq + 1} is missing"
                if (r.prevDeviceHash != prevHash) problems += "Record ${r.recordId} does not link to the previous record hash"
            }
            prevSeq = r.deviceSeq
            prevHash = r.recordHash
        }
        return problems
    }

    public fun toJson(r: SignedRecord): JsonElement = json.encodeToJsonElement(r)
}

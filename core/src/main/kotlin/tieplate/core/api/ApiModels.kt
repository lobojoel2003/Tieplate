package tieplate.core.api

import kotlinx.serialization.Serializable
import tieplate.core.ledger.SignedRecord

/*
 * Types exchanged between the Android app and the server over /api/v1.
 * They live in core so both sides compile against the same definitions.
 */

@Serializable
public enum class Role { INSPECTOR, ROADMASTER, ADMIN }

@Serializable
public data class LoginRequest(
    val username: String,
    val password: String,
)

@Serializable
public data class UserDto(
    val id: String,
    val username: String,
    val displayName: String,
    val role: Role,
    val qualification: String? = null,
    val railroadId: String,
    val railroadName: String,
)

@Serializable
public data class LoginResponse(
    val token: String,
    val expiresAt: String,
    val user: UserDto,
)

@Serializable
public data class RegisterKeyRequest(
    val deviceId: String,
    val publicKey: String,
)

@Serializable
public data class RegisterKeyResponse(
    val keyId: String,
    val deviceId: String,
    val registeredAt: String,
)

@Serializable
public data class PushRequest(
    val records: List<SignedRecord>,
)

/** The server's answer for one stored record. */
@Serializable
public data class Receipt(
    val recordId: String,
    val seq: Long,
    val entryHash: String,
    val receivedAt: String,
    val duplicate: Boolean = false,
    val warnings: List<String> = emptyList(),
)

@Serializable
public data class PushResult(
    val receipts: List<Receipt>,
    val error: String? = null,
    val failedRecordId: String? = null,
)

/** A record as stored by the server: its ledger position and the record exactly as signed. */
@Serializable
public data class StoredRecord(
    val seq: Long,
    val receivedAt: String,
    val entryHash: String,
    val prevEntryHash: String,
    val record: SignedRecord,
)

@Serializable
public data class RecordsPage(
    val records: List<StoredRecord>,
    val lastSeq: Long,
    val more: Boolean,
)

@Serializable
public data class PhotoReceipt(
    val sha256: String,
    val sizeBytes: Int,
    val stored: Boolean,
)

@Serializable
public data class ErrorDto(
    val error: String,
)

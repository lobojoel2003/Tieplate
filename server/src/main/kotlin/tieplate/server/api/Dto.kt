package tieplate.server.api

import kotlinx.serialization.Serializable
import tieplate.core.ledger.RecordCheck
import tieplate.core.ledger.SignedRecord
import tieplate.core.lrs.LineGeometry
import tieplate.core.record.TrackSegment
import tieplate.server.db.Role
import tieplate.server.service.StoredRecord

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    val displayName: String,
    val role: Role,
    val qualification: String? = null,
    val railroadId: String,
    val railroadName: String,
)

@Serializable
data class LoginResponse(val token: String, val expiresAt: String, val user: UserDto)

@Serializable
data class RegisterKeyRequest(val deviceId: String, val publicKey: String)

@Serializable
data class RegisterKeyResponse(val keyId: String, val deviceId: String, val registeredAt: String)

@Serializable
data class PushRequest(val records: List<SignedRecord>)

@Serializable
data class RecordsPage(val records: List<StoredRecord>, val lastSeq: Long, val more: Boolean)

@Serializable
data class RecordDetail(
    val stored: StoredRecord,
    val verification: RecordCheck,
    val notes: List<String>,
    val amendments: List<StoredRecord>,
    val remediations: List<StoredRecord>,
)

@Serializable
data class CreateUserRequest(
    val username: String,
    val displayName: String,
    val role: Role,
    val password: String,
    val qualification: String? = null,
)

@Serializable
data class ReferenceUpdate(val lines: List<LineGeometry>, val segments: List<TrackSegment>)

@Serializable
data class ErrorDto(val error: String)

@Serializable
data class VersionDto(val name: String, val version: String, val buildNumber: String, val commit: String, val catalogVersion: String)

@Serializable
data class WebConfig(val tileUrl: String, val tileAttribution: String, val version: String, val demo: Boolean)

@Serializable
data class PhotoReceipt(val sha256: String, val sizeBytes: Int, val stored: Boolean)

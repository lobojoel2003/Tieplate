package tieplate.server.api

import kotlinx.serialization.Serializable
import tieplate.core.api.Role
import tieplate.core.api.StoredRecord
import tieplate.core.ledger.RecordCheck
import tieplate.core.lrs.LineGeometry
import tieplate.core.record.TrackSegment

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
data class ReferenceUpdate(
    val lines: List<LineGeometry>,
    val segments: List<TrackSegment>,
)

@Serializable
data class VersionDto(
    val name: String,
    val version: String,
    val buildNumber: String,
    val commit: String,
    val catalogVersion: String,
)

@Serializable
data class WebConfig(
    val tileUrl: String,
    val tileAttribution: String,
    val version: String,
    val demo: Boolean,
)

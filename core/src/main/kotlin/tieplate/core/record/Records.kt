package tieplate.core.record

import kotlinx.serialization.Serializable
import tieplate.core.lrs.LineGeometry
import tieplate.core.part213.MeasureUnit
import tieplate.core.part213.RemedialType
import tieplate.core.part213.SegmentSchedule
import tieplate.core.part213.TrackClass
import tieplate.core.part213.TrackType

/*
 * Record payloads. These classes are serialized once, on the device that signs
 * them, and from then on the signed JSON is the record: the server and every
 * export read that JSON rather than re-serializing these classes, so a later
 * change to a class never changes an old record's hash.
 *
 * Signed payloads hold no floating point numbers: mileposts are thousandths of
 * a mile, coordinates are microdegrees, and lengths are sixteenths of an inch.
 */

@Serializable
public enum class RecordKind { INSPECTION, AMENDMENT, REMEDIATION }

@Serializable
public enum class InspectionType(
    public val label: String,
    public val cfr: String,
) {
    TRACK("Track inspection", "213.233"),
    SWITCHES("Switches, turnouts and crossings", "213.235"),
    SPECIAL("Special inspection", "213.239"),
}

@Serializable
public enum class InspectionMethod(
    public val label: String,
) {
    HI_RAIL("Hi-rail vehicle"),
    ON_FOOT("On foot"),
    HI_RAIL_AND_FOOT("Hi-rail and on foot"),
}

@Serializable
public enum class RailSide(
    public val label: String,
) {
    LEFT("Left rail"),
    RIGHT("Right rail"),
    BOTH("Both rails"),
    NOT_APPLICABLE("—"),
}

/** A uniquely identified person, as 213.241(j)(3) requires. */
@Serializable
public data class Person(
    val userId: String,
    val name: String,
    val qualification: String? = null,
)

@Serializable
public data class Measurement(
    val value: Long,
    val unit: MeasureUnit,
    val display: String,
)

@Serializable
public data class Remedy(
    val type: RemedialType,
    val description: String,
    val freightMph: Int? = null,
    val passengerMph: Int? = null,
    val reclassifiedTo: TrackClass? = null,
    /** 213.113(c) note letters chosen by the designated person, e.g. ["E", "H"]. */
    val railCodes: List<String> = emptyList(),
    /** Suggested note letters, kept beside the decision so reviewers see both. */
    val suggestedRailCodes: List<String> = emptyList(),
    /** Limits of a slow order, in thousandths of a mile. */
    val limitsFromMp: Long? = null,
    val limitsToMp: Long? = null,
    /** A deadline the remedy sets, for example joint bars within 20 days. ISO date. */
    val dueDate: String? = null,
    /** The § 213.7(a) person whose authority the operation continues under, when there is one. */
    val authorizedBy: String? = null,
)

@Serializable
public data class PhotoRef(
    val sha256: String,
    val mimeType: String,
    val sizeBytes: Long,
    val capturedAt: String,
)

/** One deviation from Part 213 found during an inspection: its location, nature and remedial action. */
@Serializable
public data class Deviation(
    val id: String,
    val code: String,
    val title: String,
    val cfr: String,
    val milepost: Long,
    val latE6: Long? = null,
    val lonE6: Long? = null,
    val rail: RailSide = RailSide.NOT_APPLICABLE,
    val measurement: Measurement? = null,
    val sharpCurveOrTurnout: Boolean = false,
    val advisedHeadline: String? = null,
    val advisedMeetsClass: TrackClass? = null,
    val remedy: Remedy,
    val photos: List<PhotoRef> = emptyList(),
    val note: String? = null,
)

/** A track inspection record with the content 213.241(b) requires. */
@Serializable
public data class InspectionPayload(
    val id: String,
    val railroadId: String,
    val lineId: String,
    val lineName: String,
    val trackName: String,
    val trackType: TrackType,
    val trackClass: TrackClass,
    val segmentIds: List<String>,
    val type: InspectionType,
    val method: InspectionMethod,
    /** Tracks actually traversed by the vehicle or walked, 213.233(b)(4). */
    val tracksTraversed: List<String>,
    /** Adjacent tracks inspected from the vehicle without traversing them, 213.233(b)(1)–(2). */
    val tracksObservedFromVehicle: List<String> = emptyList(),
    /** Local calendar date of the inspection, ISO yyyy-MM-dd. */
    val date: String,
    val timezone: String,
    val startedAt: String,
    val completedAt: String,
    val fromMp: Long,
    val toMp: Long,
    val inspector: Person,
    val deviations: List<Deviation>,
    val remarks: String? = null,
    val catalogVersion: String,
    val appVersion: String,
)

/** One changed field in an amendment: a dotted path, the value as recorded, and the corrected value. */
@Serializable
public data class AmendmentChange(
    val field: String,
    val from: String? = null,
    val to: String,
)

/** An amendment, stored apart from the record it amends (213.241(j)(6)). */
@Serializable
public data class AmendmentPayload(
    val id: String,
    val amendsRecordId: String,
    val amendsRecordHash: String,
    val reason: String,
    val changes: List<AmendmentChange>,
    val amendedAt: String,
    val author: Person,
)

/** Closes a deviation once it is repaired. The original inspection record is never touched. */
@Serializable
public data class RemediationPayload(
    val id: String,
    val inspectionRecordId: String,
    val deviationId: String,
    val code: String,
    val milepost: Long,
    val action: String,
    /** Local date of the repair. */
    val repairedOn: String,
    val restoresClass: TrackClass? = null,
    val author: Person,
    val photos: List<PhotoRef> = emptyList(),
)

// ---------------------------------------------------------------------------------------------
// Reference data (not signed): the railroad's lines and the segments it schedules inspections on.
// ---------------------------------------------------------------------------------------------

@Serializable
public data class Railroad(
    val id: String,
    val name: String,
    val reportingMark: String,
    val timezone: String,
    /** Where original records are kept, 213.241(b). */
    val recordsLocation: String,
)

@Serializable
public data class TrackSegment(
    val id: String,
    val lineId: String,
    val name: String,
    val trackName: String,
    val trackType: TrackType,
    val trackClass: TrackClass,
    val fromMp: Long,
    val toMp: Long,
    val passengerOrHeavyTonnage: Boolean = false,
    val usedLessThanWeekly: Boolean = false,
    val turnouts: Int = 0,
) {
    val schedule: SegmentSchedule get() = SegmentSchedule(trackClass, trackType, passengerOrHeavyTonnage, usedLessThanWeekly)
}

@Serializable
public data class ReferenceData(
    val railroad: Railroad,
    val lines: List<LineGeometry>,
    val segments: List<TrackSegment>,
    val catalogVersion: String,
)

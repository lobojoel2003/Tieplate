package tieplate.core.state

import kotlinx.serialization.Serializable
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.part213.DueState
import tieplate.core.part213.Frequency
import tieplate.core.part213.InspectionSchedule
import tieplate.core.part213.RemedialType
import tieplate.core.part213.ScheduleStatus
import tieplate.core.record.Deviation
import tieplate.core.record.InspectionPayload
import tieplate.core.record.InspectionType
import tieplate.core.record.RecordKind
import tieplate.core.record.ReferenceData
import tieplate.core.record.TrackSegment
import java.time.LocalDate

/** A deviation that is still open: its remedial action leaves it in track and no remediation has closed it. */
@Serializable
public data class OpenDefect(
    val recordId: String,
    val inspectionDate: String,
    val lineId: String,
    val trackName: String,
    val inspector: String,
    val deviation: Deviation,
) {
    val isSlowOrder: Boolean
        get() =
            deviation.remedy.freightMph != null &&
                deviation.remedy.type != RemedialType.REPAIRED
}

@Serializable
public data class SegmentStatus(
    val segment: TrackSegment,
    val track: ScheduleStatus,
    val switches: ScheduleStatus? = null,
    val worst: DueState,
)

/** Derives the current state of the railroad from signed records. Shared by the app and the server. */
public object TrackState {
    /** Order from most to least urgent, used to pick a segment's colour. */
    public val urgency: List<DueState> =
        listOf(DueState.OVERDUE, DueState.NEVER, DueState.DUE_SOON, DueState.BEFORE_USE, DueState.DUE, DueState.OK)

    public fun worst(vararg states: DueState?): DueState = states.filterNotNull().minBy { urgency.indexOf(it) }

    /** Segments on [lineId]/[trackName] that lie entirely between [fromMp] and [toMp] (thousandths). */
    public fun segmentsCovered(
        segments: List<TrackSegment>,
        lineId: String,
        trackName: String,
        fromMp: Long,
        toMp: Long,
        toleranceThousandths: Long = 10,
    ): List<TrackSegment> {
        val lo = minOf(fromMp, toMp) - toleranceThousandths
        val hi = maxOf(fromMp, toMp) + toleranceThousandths
        return segments.filter { it.lineId == lineId && it.trackName == trackName && it.fromMp >= lo && it.toMp <= hi }
    }

    public fun inspections(records: List<SignedRecord>): List<Pair<SignedRecord, InspectionPayload>> =
        records.filter { it.kind == RecordKind.INSPECTION }.map { it to Records.inspectionOf(it) }

    public fun openDefects(records: List<SignedRecord>): List<OpenDefect> {
        val closed =
            records
                .filter { it.kind == RecordKind.REMEDIATION }
                .map { Records.remediationOf(it) }
                .map { it.inspectionRecordId to it.deviationId }
                .toSet()
        return inspections(records)
            .flatMap { (r, p) ->
                p.deviations
                    .filter { it.remedy.type.leavesDefectOpen && (r.recordId to it.id) !in closed }
                    .map { OpenDefect(r.recordId, p.date, p.lineId, p.trackName, p.inspector.name, it) }
            }.sortedWith(compareBy({ it.lineId }, { it.deviation.milepost }))
    }

    public fun segmentStatuses(
        ref: ReferenceData,
        records: List<SignedRecord>,
        today: LocalDate,
    ): List<SegmentStatus> {
        val insp = inspections(records)
        return ref.segments.map { seg ->
            val trackDates =
                insp
                    .filter { (_, p) -> seg.id in p.segmentIds && p.type != InspectionType.SWITCHES }
                    .map { LocalDate.parse(it.second.date) }
            val switchDates =
                insp
                    .filter { (_, p) -> seg.id in p.segmentIds && p.type == InspectionType.SWITCHES }
                    .map { LocalDate.parse(it.second.date) }
            val track = InspectionSchedule.status(seg.schedule, trackDates, today)
            val switches =
                if (seg.turnouts > 0) {
                    InspectionSchedule.status(seg.schedule, switchDates, today, Frequency.SWITCHES_MONTHLY)
                } else {
                    null
                }
            SegmentStatus(seg, track, switches, worst(track.state, switches?.state))
        }
    }

    /** Amendments grouped by the record id they amend. */
    public fun amendmentsByRecord(records: List<SignedRecord>): Map<String, List<SignedRecord>> =
        records
            .filter { it.kind == RecordKind.AMENDMENT }
            .groupBy { Records.amendmentOf(it).amendsRecordId }
}

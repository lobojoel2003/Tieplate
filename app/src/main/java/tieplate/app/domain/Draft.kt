package tieplate.app.domain

import kotlinx.serialization.Serializable
import tieplate.core.lrs.GeoPoint
import tieplate.core.part213.Advice
import tieplate.core.part213.AdviceRequest
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.DefectType
import tieplate.core.part213.MeasureUnit
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialOption
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import tieplate.core.record.Deviation
import tieplate.core.record.DeviationFactory
import tieplate.core.record.InspectionMethod
import tieplate.core.record.InspectionPayload
import tieplate.core.record.InspectionType
import tieplate.core.record.Person
import tieplate.core.record.PhotoRef
import tieplate.core.record.RailSide
import tieplate.core.record.ReferenceData
import tieplate.core.record.TrackSegment
import tieplate.core.units.Sixteenths
import java.util.UUID

/** A deviation while it is being written, before the inspection is signed. */
@Serializable
data class DraftDeviation(
    val id: String = UUID.randomUUID().toString(),
    val code: String,
    val milepost: Long,
    val latE6: Long? = null,
    val lonE6: Long? = null,
    val rail: RailSide = RailSide.NOT_APPLICABLE,
    val valueText: String = "",
    val sharpCurveOrTurnout: Boolean = false,
    val breakOut: Boolean = false,
    /** Index into the advice's remedial options. */
    val optionIndex: Int? = null,
    /** Speed the inspector set for a slow order, when it differs from the suggestion. */
    val mphOverride: Int? = null,
    val description: String = "",
    val dueDate: String? = null,
    val authorizedBy: String? = null,
    val photos: List<PhotoRef> = emptyList(),
    val note: String = "",
) {
    val defect: DefectType get() = DefectCatalog[code]

    /** The measured value in the defect's unit, or null when blank or unreadable. */
    val value: Long?
        get() =
            when (defect.measure?.unit) {
                null -> {
                    null
                }

                MeasureUnit.SIXTEENTHS_INCH -> {
                    Sixteenths.parse(valueText)?.value?.toLong()
                }

                MeasureUnit.COUNT, MeasureUnit.PERCENT_HEAD_AREA -> {
                    valueText
                        .trim()
                        .removeSuffix("%")
                        .trim()
                        .toLongOrNull()
                }
            }

    fun advice(trackClass: TrackClass): Advice = RemedialAdvisor.advise(AdviceRequest(defect, trackClass, value, sharpCurveOrTurnout, breakOut))

    fun chosenOption(trackClass: TrackClass): RemedialOption? {
        val opts = advice(trackClass).options
        val o = optionIndex?.let { opts.getOrNull(it) } ?: return null
        return if (mphOverride != null && o.type in setOf(RemedialType.SLOW_ORDER, RemedialType.OTHER)) {
            o.copy(freightMph = mphOverride, passengerMph = mphOverride, label = "Slow order $mphOverride mph")
        } else {
            o
        }
    }

    /** What still blocks this deviation from being signed, or null when it is complete. */
    fun problem(trackClass: TrackClass): String? =
        when {
            defect.measure != null && value == null && !breakOut -> "Enter the ${defect.measure!!.prompt.lowercase()}"
            chosenOption(trackClass) == null -> "Choose a remedial action"
            else -> null
        }

    fun toDeviation(trackClass: TrackClass): Deviation {
        val option = requireNotNull(chosenOption(trackClass)) { "No remedial action chosen" }
        return DeviationFactory.create(
            defect = defect,
            trackClass = trackClass,
            milepost = milepost,
            option = option,
            value = value,
            display = value?.let { RemedialAdvisor.fmt(it, defect.measure!!.unit) },
            position = if (latE6 != null && lonE6 != null) GeoPoint.ofE6(latE6, lonE6) else null,
            rail = rail,
            sharpCurveOrTurnout = sharpCurveOrTurnout,
            breakOut = breakOut,
            description = description.ifBlank { null },
            dueDate = dueDate,
            authorizedBy = authorizedBy?.ifBlank { null },
            photos = photos,
            note = note.ifBlank { null },
            id = id,
        )
    }
}

/** The inspection being written. */
@Serializable
data class InspectionDraft(
    val id: String = UUID.randomUUID().toString(),
    val lineId: String,
    val trackName: String = "Main",
    val segmentIds: List<String> = emptyList(),
    val type: InspectionType = InspectionType.TRACK,
    val method: InspectionMethod = InspectionMethod.HI_RAIL,
    val tracksTraversed: List<String> = listOf("Main"),
    val startedAt: String,
    val fromMp: Long,
    val toMp: Long,
    val deviations: List<DraftDeviation> = emptyList(),
    val remarks: String = "",
) {
    fun segments(ref: ReferenceData): List<TrackSegment> = ref.segments.filter { it.id in segmentIds }

    /** The class used for advice: the highest class among the covered segments. */
    fun trackClass(ref: ReferenceData): TrackClass =
        segments(ref).maxByOrNull { it.trackClass.rank }?.trackClass
            ?: ref.segments.firstOrNull { it.lineId == lineId && it.trackName == trackName && fromMp in it.fromMp..it.toMp }?.trackClass
            ?: TrackClass.CLASS_1

    /** Class at a milepost, for advice on a single deviation. */
    fun classAt(
        ref: ReferenceData,
        milepost: Long,
    ): TrackClass =
        ref.segments.firstOrNull { it.lineId == lineId && it.trackName == trackName && milepost in it.fromMp..it.toMp }?.trackClass
            ?: trackClass(ref)

    fun problems(ref: ReferenceData): List<String> =
        buildList {
            if (segmentIds.isEmpty()) add("Choose the segments this inspection covers")
            if (tracksTraversed.isEmpty()) add("List the tracks traversed (213.233(b)(4))")
            deviations.forEach { d ->
                d.problem(classAt(ref, d.milepost))?.let { add("MP ${tieplate.core.units.Milepost(d.milepost).format(2)} ${d.defect.title}: $it") }
            }
        }

    fun toPayload(
        ref: ReferenceData,
        inspector: Person,
        date: String,
        completedAt: String,
        appVersion: String,
    ): InspectionPayload {
        val segs = segments(ref)
        val line = ref.lines.first { it.id == lineId }
        return InspectionPayload(
            id = id,
            railroadId = ref.railroad.id,
            lineId = lineId,
            lineName = line.name,
            trackName = trackName,
            trackType = segs.firstOrNull()?.trackType ?: tieplate.core.part213.TrackType.MAIN,
            trackClass = trackClass(ref),
            segmentIds = segmentIds,
            type = type,
            method = method,
            tracksTraversed = tracksTraversed,
            date = date,
            timezone = ref.railroad.timezone,
            startedAt = startedAt,
            completedAt = completedAt,
            fromMp = minOf(fromMp, toMp),
            toMp = maxOf(fromMp, toMp),
            inspector = inspector,
            deviations = deviations.sortedBy { it.milepost }.map { it.toDeviation(classAt(ref, it.milepost)) },
            remarks = remarks.ifBlank { if (deviations.isEmpty()) "No exceptions taken." else null },
            catalogVersion = DefectCatalog.VERSION,
            appVersion = appVersion,
        )
    }
}

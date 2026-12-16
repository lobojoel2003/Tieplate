package tieplate.core.record

import tieplate.core.lrs.GeoPoint
import tieplate.core.part213.AdviceRequest
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.DefectType
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialOption
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import java.util.UUID

/** Builds [Deviation]s the same way on the device, in demos and in tests. */
public object DeviationFactory {
    /** Default half-length of a slow order around the defect: 0.05 mile each side. */
    public const val SLOW_ORDER_HALF_LENGTH: Long = 50

    public fun create(
        defect: DefectType,
        trackClass: TrackClass,
        milepost: Long,
        option: RemedialOption,
        value: Long? = null,
        display: String? = null,
        position: GeoPoint? = null,
        rail: RailSide = RailSide.NOT_APPLICABLE,
        sharpCurveOrTurnout: Boolean = false,
        breakOut: Boolean = false,
        description: String? = null,
        dueDate: String? = null,
        authorizedBy: String? = null,
        photos: List<PhotoRef> = emptyList(),
        note: String? = null,
        id: String = UUID.randomUUID().toString(),
    ): Deviation {
        val advice = RemedialAdvisor.advise(AdviceRequest(defect, trackClass, value, sharpCurveOrTurnout, breakOut))
        val suggested =
            advice.options
                .firstOrNull { it.type == RemedialType.RAIL_REMEDIAL_ACTION }
                ?.railRemedy
                ?.codes
                ?.map { it.code }
                .orEmpty()
        val restricts = option.freightMph != null && option.type != RemedialType.REPAIRED
        return Deviation(
            id = id,
            code = defect.code,
            title = defect.title,
            cfr = defect.cfr,
            milepost = milepost,
            latE6 = position?.latE6,
            lonE6 = position?.lonE6,
            rail = rail,
            measurement = value?.let { Measurement(it, defect.measure!!.unit, display ?: RemedialAdvisor.fmt(it, defect.measure.unit)) },
            sharpCurveOrTurnout = sharpCurveOrTurnout,
            advisedHeadline = advice.headline,
            advisedMeetsClass = advice.meetsClass,
            remedy =
                Remedy(
                    type = option.type,
                    description = description ?: option.label,
                    freightMph = option.freightMph,
                    passengerMph = option.passengerMph,
                    reclassifiedTo = option.reclassifyTo,
                    railCodes =
                        option.railRemedy
                            ?.codes
                            ?.map { it.code }
                            .orEmpty(),
                    suggestedRailCodes = suggested,
                    limitsFromMp = if (restricts) milepost - SLOW_ORDER_HALF_LENGTH else null,
                    limitsToMp = if (restricts) milepost + SLOW_ORDER_HALF_LENGTH else null,
                    dueDate = dueDate,
                    authorizedBy = authorizedBy,
                ),
            photos = photos,
            note = note,
        )
    }

    /** Convenience for code paths that know the defect code. */
    public fun create(
        code: String,
        trackClass: TrackClass,
        milepost: Long,
        option: RemedialOption,
        value: Long? = null,
    ): Deviation = create(DefectCatalog[code], trackClass, milepost, option, value)
}

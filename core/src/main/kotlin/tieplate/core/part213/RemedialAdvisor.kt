package tieplate.core.part213

import kotlinx.serialization.Serializable
import tieplate.core.units.Sixteenths

/** What the inspector did about a deviation. Stored in signed records. */
@Serializable
public enum class RemedialType(
    public val label: String,
    public val leavesDefectOpen: Boolean,
) {
    REPAIRED("Repaired on the spot", false),
    SLOW_ORDER("Slow order", true),
    RECLASSIFIED("Reclassified to a lower class", true),
    REMOVED_FROM_SERVICE("Removed from service", true),
    RAIL_REMEDIAL_ACTION("213.113 remedial action", true),
    CLASS_1_30_DAY("Class 1 speed, up to 30 days (213.9(b))", true),
    OTHER("Other remedial action", true),
}

/** One remedial action the app offers for a deviation, with the speed it implies. */
@Serializable
public data class RemedialOption(
    val type: RemedialType,
    val label: String,
    val freightMph: Int? = null,
    val passengerMph: Int? = null,
    val reclassifyTo: TrackClass? = null,
    val railRemedy: RailRemedy? = null,
)

/** The input to [RemedialAdvisor.advise]. [value] is in the defect's [MeasureSpec.unit]. */
public data class AdviceRequest(
    val defect: DefectType,
    val trackClass: TrackClass,
    val value: Long? = null,
    val sharpCurveOrTurnout: Boolean = false,
    val breakOut: Boolean = false,
)

/** Severity used to colour the advice card. */
@Serializable
public enum class Severity { OK, LIMITED, RESTRICTED, STOP }

/** What Part 213 says about a measured or observed deviation. */
@Serializable
public data class Advice(
    val code: String,
    val cfr: String,
    val trackClass: TrackClass,
    val compliant: Boolean,
    val severity: Severity,
    val headline: String,
    val detail: String,
    /** The limit for the track's class, in the defect's unit; null when Part 213 sets none. */
    val limitAtClass: Long? = null,
    /** The highest class whose limit the measurement meets, or null when it meets none. */
    val meetsClass: TrackClass? = null,
    val maxFreightMph: Int? = null,
    val maxPassengerMph: Int? = null,
    val options: List<RemedialOption> = emptyList(),
    /** True when the advice relies on data that still needs review (the 213.113 table). */
    val needsReview: Boolean = false,
)

/**
 * Turns a measurement into the remedial action or speed limit the track's class
 * allows, following 213.5(a) (bring into compliance, halt, or operate under a
 * § 213.7(a) designated person) and 213.9(b) (reclassify to the class the track
 * still meets).
 */
public object RemedialAdvisor {
    public fun advise(req: AdviceRequest): Advice {
        val d = req.defect
        val c = req.trackClass
        if (c == TrackClass.EXCEPTED) return adviseExcepted(req)
        return when (val rule = d.rule) {
            is DefectRule.ClassLimit -> adviseClassLimit(req, rule)
            is DefectRule.FixedLimit -> adviseFixed(req, rule)
            is DefectRule.Condition -> adviseCondition(req, rule)
            is DefectRule.Rail -> adviseRail(req, rule.kind)
            DefectRule.General -> general(d, c)
        }
    }

    private fun limitFor(
        req: AdviceRequest,
        rule: DefectRule.ClassLimit,
        c: TrackClass,
    ): Long? = if (req.defect.code == "CROSSTIES") crosstieLimit(c, req.sharpCurveOrTurnout) else rule.limit(c)

    private fun passes(
        worse: Worse,
        value: Long,
        limit: Long?,
    ): Boolean =
        when {
            limit == null -> true
            worse == Worse.HIGHER -> value <= limit
            else -> value >= limit
        }

    private fun adviseClassLimit(
        req: AdviceRequest,
        rule: DefectRule.ClassLimit,
    ): Advice {
        val d = req.defect
        val c = req.trackClass
        val value = req.value ?: return needsMeasurement(d, c)
        val limit = limitFor(req, rule, c)
        val meets = TrackClass.numbered.firstOrNull { passes(rule.worse, value, limitFor(req, rule, it)) }
        val unit = d.measure?.unit ?: MeasureUnit.SIXTEENTHS_INCH
        if (passes(rule.worse, value, limit)) {
            return Advice(
                d.code,
                d.cfr,
                c,
                compliant = true,
                severity = Severity.OK,
                headline = "Within ${c.label} limit",
                detail =
                    limit?.let { "${fmt(value, unit)} meets the ${c.label} limit of ${fmt(it, unit)} (${d.cfr})." }
                        ?: "Part 213 sets no ${d.title.lowercase()} limit for ${c.label} track (${d.cfr}).",
                limitAtClass = limit,
                meetsClass = meets ?: c,
                maxFreightMph = c.maxFreightMph,
                maxPassengerMph = c.maxPassengerMph,
                options = listOf(RemedialOption(RemedialType.OTHER, "No action required")),
            )
        }
        val over = kotlin.math.abs(value - (limit ?: value))
        val headline =
            "${if (rule.worse == Worse.HIGHER) "Exceeds" else "Below"} ${c.label} limit " +
                "${fmt(limit!!, unit)} by ${fmt(over, unit)}"
        return if (meets != null) {
            reclassify(d, c, meets, headline, "${fmt(value, unit)} meets ${meets.label} (${fmt(limitFor(req, rule, meets), unit)}).", limit)
        } else {
            belowClass1(d, c, headline, "${fmt(value, unit)} does not meet the Class 1 limit either.", limit)
        }
    }

    private fun adviseFixed(
        req: AdviceRequest,
        rule: DefectRule.FixedLimit,
    ): Advice {
        val d = req.defect
        val c = req.trackClass
        val value = req.value ?: return needsMeasurement(d, c)
        val unit = d.measure?.unit ?: MeasureUnit.SIXTEENTHS_INCH
        if (passes(rule.worse, value, rule.limit)) {
            return Advice(
                d.code,
                d.cfr,
                c,
                true,
                Severity.OK,
                "Within limit",
                "${fmt(value, unit)} meets the ${fmt(rule.limit, unit)} limit (${d.cfr}).",
                limitAtClass = rule.limit,
                meetsClass = c,
                maxFreightMph = c.maxFreightMph,
                maxPassengerMph = c.maxPassengerMph,
                options = listOf(RemedialOption(RemedialType.OTHER, "No action required")),
            )
        }
        val headline = "${if (rule.worse == Worse.HIGHER) "Exceeds" else "Below"} the ${fmt(rule.limit, unit)} limit"
        val cap = rule.speedCapMph
        return if (cap != null) {
            val mph = minOf(cap, c.maxFreightMph)
            Advice(
                d.code,
                d.cfr,
                c,
                false,
                Severity.RESTRICTED,
                headline,
                "${d.cfr} limits speed over this location to $cap mph until repaired.",
                limitAtClass = rule.limit,
                maxFreightMph = mph,
                maxPassengerMph = minOf(cap, c.maxPassengerMph ?: cap),
                options =
                    listOf(
                        RemedialOption(RemedialType.SLOW_ORDER, "Slow order $mph mph", freightMph = mph, passengerMph = mph),
                        RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                        RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                    ),
            )
        } else {
            Advice(
                d.code,
                d.cfr,
                c,
                false,
                Severity.STOP,
                headline,
                "${d.cfr} applies to every class of track. Repair before use, or remove from service.",
                limitAtClass = rule.limit,
                options =
                    listOf(
                        RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                        RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                        RemedialOption(RemedialType.OTHER, "Other remedial action"),
                    ),
            )
        }
    }

    private fun adviseCondition(
        req: AdviceRequest,
        rule: DefectRule.Condition,
    ): Advice {
        val d = req.defect
        val c = req.trackClass
        if (c !in rule.appliesTo) {
            return Advice(
                d.code,
                d.cfr,
                c,
                true,
                Severity.OK,
                "Not a deviation on ${c.label} track",
                "${d.cfr} does not apply to ${c.label} track. Record it if it needs watching.",
                meetsClass = c,
                maxFreightMph = c.maxFreightMph,
                maxPassengerMph = c.maxPassengerMph,
                options = listOf(RemedialOption(RemedialType.OTHER, "Note only")),
            )
        }
        val fallback = rule.fallbackClass
        return if (fallback != null) {
            reclassify(d, c, fallback, "Not allowed on ${c.label} track", "${d.cfr} allows this condition on ${fallback.label} track.", null)
        } else {
            belowClass1(d, c, "Not allowed on any class of track", "${d.cfr} applies to every class.", null)
        }
    }

    private fun adviseRail(
        req: AdviceRequest,
        kind: RailDefectKind,
    ): Advice {
        val d = req.defect
        val c = req.trackClass
        if (kind.sizing != RailSizing.NONE && req.value == null && !req.breakOut) return needsMeasurement(d, c)
        val remedies = RailDefectTable.remedies(kind, req.value, req.breakOut)
        if (remedies.isEmpty()) {
            return Advice(
                d.code,
                d.cfr,
                c,
                false,
                Severity.LIMITED,
                "Size below the table",
                "The measured size is below the smallest size in the 213.113(c) table. Verify the measurement; " +
                    "the § 213.7 designated person decides whether the track may continue in use.",
                options = listOf(RemedialOption(RemedialType.OTHER, "Monitor and re-measure")),
                needsReview = true,
            )
        }
        val options =
            remedies.map { remedy ->
                val speeds = remedy.codes.mapNotNull { it.freightSpeedFor(c) }
                val mph = speeds.minOrNull()
                RemedialOption(
                    RemedialType.RAIL_REMEDIAL_ACTION,
                    "Remedial action ${remedy.label}" + (mph?.let { " · $it mph" } ?: ""),
                    freightMph = mph,
                    passengerMph = mph,
                    railRemedy = remedy,
                )
            } + RemedialOption(RemedialType.REPAIRED, "Rail replaced or repaired") +
                RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service")
        val first = remedies.first()
        val firstMph = first.codes.mapNotNull { it.freightSpeedFor(c) }.minOrNull()
        val severity =
            when {
                first.codes.any { it == RemedialActionCode.A || it == RemedialActionCode.A2 } -> Severity.STOP
                firstMph != null -> Severity.RESTRICTED
                else -> Severity.LIMITED
            }
        return Advice(
            d.code,
            d.cfr,
            c,
            false,
            severity,
            "Remedial action ${remedies.joinToString(" or ") { it.label }}",
            first.codes.joinToString(" ") { "${it.code}: ${it.summary}." } +
                " A person designated under § 213.7 must decide whether the track may continue in use (213.113(a)).",
            maxFreightMph = firstMph,
            maxPassengerMph = firstMph,
            options = options,
            needsReview = RailDefectTable.NEEDS_REVIEW,
        )
    }

    private fun adviseExcepted(req: AdviceRequest): Advice {
        val d = req.defect
        val c = TrackClass.EXCEPTED
        val rule = d.rule
        if (rule is DefectRule.ClassLimit && rule.appliesToExcepted) {
            val value = req.value ?: return needsMeasurement(d, c)
            val limit = rule.limit(c)!!
            val unit = d.measure?.unit ?: MeasureUnit.SIXTEENTHS_INCH
            return if (passes(rule.worse, value, limit)) {
                Advice(
                    d.code,
                    d.cfr,
                    c,
                    true,
                    Severity.OK,
                    "Within excepted-track limit",
                    "${fmt(value, unit)} meets the 213.4(e)(4) excepted track limit of ${fmt(limit, unit)}.",
                    limitAtClass = limit,
                    meetsClass = c,
                    maxFreightMph = 10,
                    options = listOf(RemedialOption(RemedialType.OTHER, "No action required")),
                )
            } else {
                Advice(
                    d.code,
                    "213.4(e)(4)",
                    c,
                    false,
                    Severity.STOP,
                    "Exceeds excepted-track gage ${fmt(limit, unit)}",
                    "Gage on excepted track may not exceed 4′ 10¼″. Repair before use or remove from service.",
                    limitAtClass = limit,
                    options =
                        listOf(
                            RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                            RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                        ),
                )
            }
        }
        return Advice(
            d.code,
            d.cfr,
            c,
            true,
            Severity.LIMITED,
            "Excepted track",
            "Under 213.5(b), excepted track need not comply with Subparts B–E unless stated. Operations are limited to " +
                "10 mph with no occupied passenger trains and at most five placarded hazmat cars (213.4(e)). Record the " +
                "condition and the action you take.",
            meetsClass = c,
            maxFreightMph = 10,
            options =
                listOf(
                    RemedialOption(RemedialType.OTHER, "Note only"),
                    RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                    RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                ),
        )
    }

    private fun general(
        d: DefectType,
        c: TrackClass,
    ): Advice =
        Advice(
            d.code,
            d.cfr,
            c,
            false,
            Severity.LIMITED,
            "Initiate remedial action",
            "${d.cfr} sets no class-based limit. Under 213.233(d) the inspector initiates remedial action immediately; " +
                "choose the action and speed that make the location safe.",
            maxFreightMph = c.maxFreightMph,
            maxPassengerMph = c.maxPassengerMph,
            options =
                listOf(
                    RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                    RemedialOption(RemedialType.SLOW_ORDER, "Slow order"),
                    RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                    RemedialOption(RemedialType.OTHER, "Other remedial action"),
                ),
        )

    private fun reclassify(
        d: DefectType,
        c: TrackClass,
        to: TrackClass,
        headline: String,
        why: String,
        limit: Long?,
    ): Advice =
        Advice(
            d.code,
            d.cfr,
            c,
            false,
            Severity.RESTRICTED,
            headline,
            "$why Under 213.9(b) the segment drops to ${to.label}: ${to.maxFreightMph} mph freight" +
                (to.maxPassengerMph?.let { ", $it mph passenger" } ?: "") + ". Repair to restore ${c.label}.",
            limitAtClass = limit,
            meetsClass = to,
            maxFreightMph = to.maxFreightMph,
            maxPassengerMph = to.maxPassengerMph,
            options =
                listOf(
                    RemedialOption(
                        RemedialType.RECLASSIFIED,
                        "Reclassify to ${to.label} · ${to.maxFreightMph} mph",
                        freightMph = to.maxFreightMph,
                        passengerMph = to.maxPassengerMph,
                        reclassifyTo = to,
                    ),
                    RemedialOption(RemedialType.SLOW_ORDER, "Slow order ${to.maxFreightMph} mph", to.maxFreightMph, to.maxPassengerMph),
                    RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                    RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                ),
        )

    private fun belowClass1(
        d: DefectType,
        c: TrackClass,
        headline: String,
        why: String,
        limit: Long?,
    ): Advice =
        Advice(
            d.code,
            d.cfr,
            c,
            false,
            Severity.STOP,
            headline,
            "$why Repair it, remove the track from service, or under 213.9(b) a person designated under § 213.7(a) may allow " +
                "Class 1 speeds for up to 30 days.",
            limitAtClass = limit,
            options =
                listOf(
                    RemedialOption(RemedialType.REPAIRED, "Repaired on the spot"),
                    RemedialOption(RemedialType.REMOVED_FROM_SERVICE, "Remove from service"),
                    RemedialOption(
                        RemedialType.CLASS_1_30_DAY,
                        "Class 1 for up to 30 days (213.7(a) authority)",
                        freightMph = TrackClass.CLASS_1.maxFreightMph,
                        passengerMph = TrackClass.CLASS_1.maxPassengerMph,
                        reclassifyTo = TrackClass.CLASS_1,
                    ),
                ),
        )

    private fun needsMeasurement(
        d: DefectType,
        c: TrackClass,
    ): Advice =
        Advice(
            d.code,
            d.cfr,
            c,
            false,
            Severity.LIMITED,
            "Enter a measurement",
            "Enter the ${d.measure?.prompt?.lowercase() ?: "measurement"} to see what ${c.label} allows.",
        )

    /** Formats a value in [unit] for advice text. */
    public fun fmt(
        value: Long?,
        unit: MeasureUnit,
    ): String =
        when (value) {
            null -> {
                "n/a"
            }

            else -> {
                when (unit) {
                    MeasureUnit.SIXTEENTHS_INCH -> Sixteenths(value.toInt()).format()
                    MeasureUnit.COUNT -> value.toString()
                    MeasureUnit.PERCENT_HEAD_AREA -> "$value%"
                }
            }
        }
}

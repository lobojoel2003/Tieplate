package tieplate.core.part213

import kotlinx.serialization.Serializable
import tieplate.core.units.Sixteenths

/** How a defect is grouped in the picker. */
@Serializable
public enum class DefectGroup(
    public val label: String,
) {
    GEOMETRY("Track geometry"),
    TIES("Crossties"),
    RAIL("Rail"),
    JOINTS("Joints and rail ends"),
    TURNOUTS("Turnouts and crossings"),
    FASTENINGS("Plates and fastenings"),
    ROADBED("Roadbed"),
}

/** Units a measured value can be entered in. Values are always whole numbers. */
@Serializable
public enum class MeasureUnit(
    public val label: String,
) {
    SIXTEENTHS_INCH("in"),
    COUNT("count"),
    PERCENT_HEAD_AREA("% of head area"),
}

/** Whether a larger or a smaller measurement is the bad direction. */
@Serializable
public enum class Worse { HIGHER, LOWER }

/** What the inspector is asked to measure for a defect. */
public data class MeasureSpec(
    val unit: MeasureUnit,
    val prompt: String,
    val worse: Worse,
    val example: String,
)

/** The evaluation rule behind a defect type. */
public sealed interface DefectRule {
    /** A limit that changes with the class of track (a `null` limit means "not applicable to that class"). */
    public data class ClassLimit(
        val worse: Worse,
        val limit: (TrackClass) -> Long?,
        /** True when 213.4/213.5(b) make the limit apply to excepted track too (gage only). */
        val appliesToExcepted: Boolean = false,
    ) : DefectRule

    /** One limit for every class of track. A violation means repair or a fixed speed cap. */
    public data class FixedLimit(
        val worse: Worse,
        val limit: Long,
        val speedCapMph: Int? = null,
    ) : DefectRule

    /**
     * A condition (no measurement) prohibited on [appliesTo]. When found on such track, the track can still
     * run at [fallbackClass] if one is given; otherwise it must be repaired or removed from service.
     */
    public data class Condition(
        val appliesTo: Set<TrackClass>,
        val fallbackClass: TrackClass?,
    ) : DefectRule

    /** A defective rail sized against the 213.113(c) table. */
    public data class Rail(
        val kind: RailDefectKind,
    ) : DefectRule

    /** A requirement with no class-based limit (drainage, vegetation, switch fit). Remedial action is the inspector's. */
    public data object General : DefectRule
}

/** One entry in the Part 213 defect list. */
public class DefectType(
    public val code: String,
    public val title: String,
    public val cfr: String,
    public val group: DefectGroup,
    public val description: String,
    public val measure: MeasureSpec?,
    public val rule: DefectRule,
    /** True when the 213.109 crosstie column or similar depends on curvature or turnouts. */
    public val asksSharpCurveOrTurnout: Boolean = false,
) {
    override fun toString(): String = "$code ($cfr)"
}

/**
 * The defects an inspector can tap, each tied to the section of 49 CFR Part 213
 * it comes from. Codes are stable identifiers stored in signed records, so a
 * code is never reused or renamed once released.
 */
public object DefectCatalog {
    /** Bumped whenever an entry or limit changes so records state which catalog they used. */
    public const val VERSION: String = "2026.12"

    private val inchesHigher = MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Measured", Worse.HIGHER, "1 3/4")

    private fun s(v: Sixteenths?): Long? = v?.value?.toLong()

    public val all: List<DefectType> =
        listOf(
            // Geometry ---------------------------------------------------------------------------------
            DefectType(
                "GAGE_WIDE",
                "Wide gage",
                "213.53(b)",
                DefectGroup.GEOMETRY,
                "Gage measured 5/8 in below the top of the rail head exceeds the maximum for the class.",
                MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Gage", Worse.HIGHER, "4' 9 7/8"),
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.gageMax(it)) }, appliesToExcepted = true),
            ),
            DefectType(
                "GAGE_TIGHT",
                "Tight gage",
                "213.53(b)",
                DefectGroup.GEOMETRY,
                "Gage is less than 4 ft 8 in.",
                MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Gage", Worse.LOWER, "4' 7 7/8"),
                DefectRule.ClassLimit(Worse.LOWER, { if (it == TrackClass.EXCEPTED) null else s(Limits.gageMin) }),
            ),
            DefectType(
                "ALINEMENT_TANGENT",
                "Alinement, tangent (62 ft line)",
                "213.55(a)",
                DefectGroup.GEOMETRY,
                "Deviation of the mid-offset from a 62-foot line on tangent track.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.alinementTangent62(it)) }),
            ),
            DefectType(
                "ALINEMENT_CURVE_31",
                "Alinement, curve (31 ft chord)",
                "213.55(a)",
                DefectGroup.GEOMETRY,
                "Deviation of the mid-ordinate from a 31-foot chord on curved track. Not applicable to Classes 1 and 2.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.alinementCurve31(it)) }),
            ),
            DefectType(
                "ALINEMENT_CURVE_62",
                "Alinement, curve (62 ft chord)",
                "213.55(a)",
                DefectGroup.GEOMETRY,
                "Deviation of the mid-ordinate from a 62-foot chord on curved track.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.alinementCurve62(it)) }),
            ),
            DefectType(
                "PROFILE",
                "Profile (62 ft chord)",
                "213.63(a)",
                DefectGroup.GEOMETRY,
                "Deviation from uniform profile on either rail at the mid-ordinate of a 62-foot chord.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.profile62(it)) }),
            ),
            DefectType(
                "CROSSLEVEL",
                "Crosslevel",
                "213.63(a)",
                DefectGroup.GEOMETRY,
                "Deviation from zero crosslevel on tangent, or reverse elevation on curves.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.crosslevel(it)) }),
            ),
            DefectType(
                "WARP",
                "Warp (crosslevel within 62 ft)",
                "213.63(a)",
                DefectGroup.GEOMETRY,
                "Difference in crosslevel between any two points less than 62 feet apart.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.warp62(it)) }),
            ),
            DefectType(
                "SPIRAL_WARP",
                "Spiral warp (per 31 ft)",
                "213.63(a) note *",
                DefectGroup.GEOMETRY,
                "Variation in crosslevel on spirals per 31 feet, where a pre-1998 engineering decision applies.",
                inchesHigher,
                DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.spiralWarp31(it)) }),
            ),
            // Crossties --------------------------------------------------------------------------------
            DefectType(
                "CROSSTIES",
                "Insufficient crossties (39 ft)",
                "213.109(b)(4)",
                DefectGroup.TIES,
                "Count of non-defective crossties in a 39-foot segment.",
                MeasureSpec(MeasureUnit.COUNT, "Good ties in 39 ft", Worse.LOWER, "7"),
                DefectRule.ClassLimit(Worse.LOWER, { null }),
                asksSharpCurveOrTurnout = true,
            ),
            DefectType(
                "JOINT_TIE",
                "No effective tie at joint",
                "213.109(e)",
                DefectGroup.TIES,
                "No non-defective crosstie within the distance 213.109(e) requires of a rail joint.",
                null,
                DefectRule.Condition(TrackClass.numbered.toSet(), null),
            ),
            // Rail -------------------------------------------------------------------------------------
        ) +
            RailDefectKind.entries.map { kind ->
                DefectType(
                    "RAIL_${kind.name}",
                    kind.title,
                    "213.113",
                    DefectGroup.RAIL,
                    railDescription(kind),
                    when (kind.sizing) {
                        RailSizing.PERCENT_HEAD_AREA -> MeasureSpec(MeasureUnit.PERCENT_HEAD_AREA, "Size", Worse.HIGHER, "30")
                        RailSizing.LENGTH -> MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Length", Worse.HIGHER, "2 1/2")
                        RailSizing.NONE -> null
                    },
                    DefectRule.Rail(kind),
                )
            } +
            listOf(
                // Joints and rail ends ---------------------------------------------------------------------
                DefectType(
                    "MISMATCH_TREAD",
                    "Rail end mismatch, tread",
                    "213.115",
                    DefectGroup.JOINTS,
                    "Mismatch of rail ends at a joint, on the tread.",
                    inchesHigher,
                    DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.mismatchTread(it)) }),
                ),
                DefectType(
                    "MISMATCH_GAGE",
                    "Rail end mismatch, gage side",
                    "213.115",
                    DefectGroup.JOINTS,
                    "Mismatch of rail ends at a joint, on the gage side.",
                    inchesHigher,
                    DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.mismatchGageSide(it)) }),
                ),
                DefectType(
                    "JOINT_BAR_CRACKED",
                    "Joint bar cracked or broken",
                    "213.121(b)",
                    DefectGroup.JOINTS,
                    "Cracked or broken joint bar, or wear that allows excessive vertical movement, on Classes 3–5.",
                    null,
                    DefectRule.Condition(setOf(TrackClass.CLASS_3, TrackClass.CLASS_4, TrackClass.CLASS_5), TrackClass.CLASS_2),
                ),
                DefectType(
                    "JOINT_BAR_CENTER_CRACK",
                    "Joint bar cracked between middle bolt holes",
                    "213.121(c)",
                    DefectGroup.JOINTS,
                    "A joint bar cracked or broken between the middle two bolt holes must be replaced.",
                    null,
                    DefectRule.Condition(TrackClass.numbered.toSet(), null),
                ),
                DefectType(
                    "JOINT_BOLTS",
                    "Missing joint bolts",
                    "213.121(d)",
                    DefectGroup.JOINTS,
                    "Bolts per rail at a joint: at least two on Classes 2–5, at least one on Class 1.",
                    MeasureSpec(MeasureUnit.COUNT, "Bolts in the rail end", Worse.LOWER, "1"),
                    DefectRule.ClassLimit(Worse.LOWER, { Limits.boltsPerRailEnd(it)?.toLong() }),
                ),
                DefectType(
                    "TORCH_CUT_BOLT_HOLE",
                    "Torch-cut bolt hole",
                    "213.121(g)",
                    DefectGroup.JOINTS,
                    "A torch-cut or burned bolt hole is not allowed in Classes 2–5.",
                    null,
                    DefectRule.Condition(setOf(TrackClass.CLASS_2, TrackClass.CLASS_3, TrackClass.CLASS_4, TrackClass.CLASS_5), TrackClass.CLASS_1),
                ),
                DefectType(
                    "TORCH_CUT_RAIL_END",
                    "Torch-cut rail end",
                    "213.122",
                    DefectGroup.JOINTS,
                    "A torch-cut rail end in Classes 3–5 limits speed to the Class 2 maximum until removed.",
                    null,
                    DefectRule.Condition(setOf(TrackClass.CLASS_3, TrackClass.CLASS_4, TrackClass.CLASS_5), TrackClass.CLASS_2),
                ),
                // Plates and fastenings --------------------------------------------------------------------
                DefectType(
                    "TIE_PLATES",
                    "Missing tie plates",
                    "213.123(a)",
                    DefectGroup.FASTENINGS,
                    "Classes 3–5 with timber ties need tie plates on at least 8 of any 10 consecutive ties.",
                    MeasureSpec(MeasureUnit.COUNT, "Plated ties out of 10", Worse.LOWER, "7"),
                    DefectRule.ClassLimit(Worse.LOWER, { if (it.rank >= 3) Limits.TIE_PLATES_PER_10_TIES_MIN.toLong() else null }),
                ),
                DefectType(
                    "FASTENERS",
                    "Ineffective rail fastening",
                    "213.127",
                    DefectGroup.FASTENINGS,
                    "The fastening system does not effectively maintain gage.",
                    null,
                    DefectRule.General,
                ),
                // Turnouts and crossings -------------------------------------------------------------------
                DefectType(
                    "SWITCH_POINT_FIT",
                    "Switch point does not fit stock rail",
                    "213.135(b)",
                    DefectGroup.TURNOUTS,
                    "A switch point does not fit its stock rail in either closed position.",
                    null,
                    DefectRule.General,
                ),
                DefectType(
                    "SWITCH_STAND",
                    "Switch stand or rod loose",
                    "213.135(e)",
                    DefectGroup.TURNOUTS,
                    "Switch stand or connecting rod not securely fastened, or excessive lost motion.",
                    null,
                    DefectRule.General,
                ),
                DefectType(
                    "SWITCH_POINT_WORN",
                    "Chipped or worn switch point",
                    "213.135(h)",
                    DefectGroup.TURNOUTS,
                    "Unusually chipped or worn switch point, or metal flow preventing closure.",
                    null,
                    DefectRule.General,
                ),
                DefectType(
                    "FLANGEWAY_WIDTH",
                    "Narrow flangeway",
                    "213.133(c)",
                    DefectGroup.TURNOUTS,
                    "Flangeway at a turnout or track crossing narrower than 1 1/2 in.",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Width", Worse.LOWER, "1 3/8"),
                    DefectRule.FixedLimit(Worse.LOWER, Limits.flangewayWidthMin.value.toLong()),
                ),
                DefectType(
                    "FROG_FLANGEWAY_DEPTH",
                    "Shallow frog flangeway",
                    "213.137(a)",
                    DefectGroup.TURNOUTS,
                    "Frog flangeway depth below 1 3/8 in (Class 1) or 1 1/2 in (Classes 2–5).",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Depth", Worse.LOWER, "1 3/8"),
                    DefectRule.ClassLimit(Worse.LOWER, { s(Limits.frogFlangewayDepthMin(it)) }),
                ),
                DefectType(
                    "FROG_POINT_WORN",
                    "Frog point chipped or worn",
                    "213.137(b)",
                    DefectGroup.TURNOUTS,
                    "Frog point chipped, broken or worn more than 5/8 in down and 6 in back. Measure the depth.",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Depth", Worse.HIGHER, "3/4"),
                    DefectRule.FixedLimit(Worse.HIGHER, Limits.frogPointWearDepth.value.toLong(), Limits.FROG_WEAR_SPEED_MPH),
                ),
                DefectType(
                    "FROG_TREAD_WORN",
                    "Frog tread worn",
                    "213.137(c)",
                    DefectGroup.TURNOUTS,
                    "Tread portion of a frog casting worn more than 3/8 in below original contour.",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Wear", Worse.HIGHER, "1/2"),
                    DefectRule.FixedLimit(Worse.HIGHER, Limits.frogTreadWear.value.toLong(), Limits.FROG_WEAR_SPEED_MPH),
                ),
                DefectType(
                    "GUARD_CHECK",
                    "Guard check gage",
                    "213.143(a)",
                    DefectGroup.TURNOUTS,
                    "Distance from the frog gage line to the guard line of its guard rail is below the minimum.",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Guard check gage", Worse.LOWER, "4' 6"),
                    DefectRule.ClassLimit(Worse.LOWER, { s(Limits.guardCheckMin(it)) }),
                ),
                DefectType(
                    "GUARD_FACE",
                    "Guard face gage",
                    "213.143(a)",
                    DefectGroup.TURNOUTS,
                    "Distance between guard lines is above the maximum.",
                    MeasureSpec(MeasureUnit.SIXTEENTHS_INCH, "Guard face gage", Worse.HIGHER, "4' 5 3/8"),
                    DefectRule.ClassLimit(Worse.HIGHER, { s(Limits.guardFaceMax(it)) }),
                ),
                // Roadbed ----------------------------------------------------------------------------------
                DefectType(
                    "DRAINAGE",
                    "Obstructed drainage",
                    "213.33",
                    DefectGroup.ROADBED,
                    "A drainage or water-carrying facility under or next to the roadbed is obstructed.",
                    null,
                    DefectRule.General,
                ),
                DefectType(
                    "VEGETATION",
                    "Vegetation",
                    "213.37",
                    DefectGroup.ROADBED,
                    "Vegetation is a fire hazard, obstructs signs or signals, or interferes with trackside duties.",
                    null,
                    DefectRule.General,
                ),
                DefectType(
                    "BALLAST",
                    "Insufficient ballast",
                    "213.103",
                    DefectGroup.ROADBED,
                    "Ballast does not distribute load, restrain the track, drain, or hold surface and alinement.",
                    null,
                    DefectRule.General,
                ),
            )

    private val byCode: Map<String, DefectType> = all.associateBy { it.code }

    init {
        require(byCode.size == all.size) { "Duplicate defect code in catalog" }
    }

    public fun find(code: String): DefectType? = byCode[code]

    public operator fun get(code: String): DefectType = byCode[code] ?: error("Unknown defect code $code")

    public fun byGroup(): Map<DefectGroup, List<DefectType>> = all.groupBy { it.group }

    /** Case-insensitive search over title, code and CFR reference. */
    public fun search(query: String): List<DefectType> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter { q in it.title.lowercase() || q in it.code.lowercase() || q in it.cfr }
    }

    private fun railDescription(kind: RailDefectKind): String =
        when (kind.sizing) {
            RailSizing.PERCENT_HEAD_AREA -> "${kind.title}: enter the percent of rail head cross-sectional area weakened."
            RailSizing.LENGTH -> "${kind.title}: enter the length of the defect."
            RailSizing.NONE -> "${kind.title}: remedial action does not depend on size."
        }
}

/** Crosstie rule needs curvature context, so it is resolved here rather than in the catalog lambda. */
internal fun crosstieLimit(
    c: TrackClass,
    sharpCurveOrTurnout: Boolean,
): Long? = Limits.crosstiesPer39Ft(c, sharpCurveOrTurnout)?.toLong()

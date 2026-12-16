package tieplate.core.part213

import kotlinx.serialization.Serializable

/**
 * Remedial action notes for defective rail, 49 CFR 213.113(c).
 *
 * [freightCapMph] is the speed ceiling the note itself sets, before the
 * class maximum from 213.9 is applied; `null` means the note sets no speed.
 */
@Serializable
public enum class RemedialActionCode(
    public val code: String,
    public val summary: String,
    public val text: String,
    public val freightCapMph: Int?,
) {
    A(
        "A",
        "Visual supervision of each move",
        "Assign a person designated under § 213.7 to visually supervise each operation over the defective rail.",
        null,
    ),
    A2(
        "A2",
        "Visual inspection, then 10 mph for up to 24 hours",
        "Assign a person designated under § 213.7 to make a visual inspection. After the visual inspection, that person " +
            "may authorize operation to continue without continuous visual supervision at a maximum of 10 mph for up to " +
            "24 hours prior to another such visual inspection or replacement or repair of the rail.",
        10,
    ),
    B(
        "B",
        "Limit speed to 30 mph or less as authorized",
        "Limit operating speed over the defective rail to that authorized by a person designated under § 213.7(a) who has " +
            "at least one year of supervisory experience in railroad track maintenance. The speed cannot be over 30 mph " +
            "or the maximum allowable speed under § 213.9 for the class of track, whichever is lower.",
        30,
    ),
    C(
        "C",
        "Joint bars within 20 days; 30 mph until applied (Classes 3–5)",
        "Apply joint bars bolted only through the outermost holes to the defect within 20 days after it is determined to " +
            "continue the track in use. In Classes 3 through 5 track, limit speed to 30 mph until joint bars are applied; " +
            "thereafter limit speed to 50 mph or the § 213.9 maximum for the class, whichever is lower.",
        30,
    ),
    D(
        "D",
        "Joint bars within 10 days; 30 mph until applied (Classes 3–5)",
        "Apply joint bars bolted only through the outermost holes to the defect within 10 days after it is determined to " +
            "continue the track in use. In Classes 3 through 5 track, limit speed to 30 mph or less as authorized by a " +
            "person designated under § 213.7(a) until joint bars are applied; thereafter limit speed to 50 mph or the " +
            "§ 213.9 maximum for the class, whichever is lower.",
        30,
    ),
    E("E", "Apply joint bars per § 213.121(d) and (e)", "Apply joint bars to the defect and bolt in accordance with § 213.121(d) and (e).", null),
    F("F", "Inspect the rail in 90 days", "Inspect the rail 90 days after it is determined to continue the track in use.", null),
    G("G", "Inspect the rail in 30 days", "Inspect the rail 30 days after it is determined to continue the track in use.", null),
    H(
        "H",
        "Limit speed to 50 mph",
        "Limit operating speed over the defective rail to 50 mph or the maximum allowable speed under § 213.9 for the " +
            "class of track, whichever is lower.",
        50,
    ),
    I(
        "I",
        "Limit speed to 30 mph",
        "Limit operating speed over the defective rail to 30 mph or the maximum allowable speed under § 213.9 for the " +
            "class of track, whichever is lower.",
        30,
    ),
    ;

    /** Speed allowed on track of class [c] under this note, or null when the note does not set one. */
    public fun freightSpeedFor(c: TrackClass): Int? {
        val cap =
            when (this) {
                // C and D only impose 30 mph on Classes 3 through 5.
                C, D -> if (c.rank >= 3) 30 else null

                else -> freightCapMph
            } ?: return null
        return minOf(cap, c.maxFreightMph)
    }
}

/** How a rail defect is sized for the 213.113(c) table. */
@Serializable
public enum class RailSizing { PERCENT_HEAD_AREA, LENGTH, NONE }

/**
 * One alternative remedy from the table: all codes in [codes] apply together,
 * for example "E and H".
 */
@Serializable
public data class RailRemedy(
    val codes: List<RemedialActionCode>,
) {
    val label: String get() = codes.joinToString(" and ") { it.code }
}

/**
 * The 213.113(c) defective rail table.
 *
 * The eCFR publishes this table only as an image, so these rows were entered
 * by hand and are flagged [NEEDS_REVIEW]. The app always shows them as
 * suggestions that the § 213.7 designated person confirms or changes, and it
 * records both the suggestion and the decision.
 */
public object RailDefectTable {
    public const val NEEDS_REVIEW: Boolean = true

    public data class Row(
        /** Lower bound, exclusive for lengths and inclusive for percentages; null means open. */
        val from: Long?,
        /** Upper bound, inclusive for lengths and exclusive for percentages; null means open. */
        val to: Long?,
        val remedies: List<RailRemedy>,
    )

    private fun r(vararg codes: RemedialActionCode) = RailRemedy(codes.toList())

    private val fissureRows =
        listOf(
            Row(5, 70, listOf(r(RemedialActionCode.B))),
            Row(70, 100, listOf(r(RemedialActionCode.A2))),
            Row(100, null, listOf(r(RemedialActionCode.A))),
        )

    private val detailFractureRows =
        listOf(
            Row(5, 25, listOf(r(RemedialActionCode.C))),
            Row(25, 80, listOf(r(RemedialActionCode.D))),
            Row(80, 100, listOf(r(RemedialActionCode.A2), r(RemedialActionCode.E, RemedialActionCode.H))),
            Row(100, null, listOf(r(RemedialActionCode.A), r(RemedialActionCode.E, RemedialActionCode.H))),
        )

    // Lengths in sixteenths of an inch.
    private val splitRows =
        listOf(
            Row(0, 32, listOf(r(RemedialActionCode.H, RemedialActionCode.F))),
            Row(32, 64, listOf(r(RemedialActionCode.I, RemedialActionCode.G))),
            Row(64, null, listOf(r(RemedialActionCode.B))),
        )

    private val boltHoleRows =
        listOf(
            Row(0, 16, listOf(r(RemedialActionCode.H, RemedialActionCode.F))),
            Row(16, 24, listOf(r(RemedialActionCode.H, RemedialActionCode.G))),
            Row(24, null, listOf(r(RemedialActionCode.B))),
        )

    private val brokenBaseRows =
        listOf(
            Row(0, 96, listOf(r(RemedialActionCode.D))),
            Row(96, null, listOf(r(RemedialActionCode.A), r(RemedialActionCode.E, RemedialActionCode.I))),
        )

    internal fun rowsFor(kind: RailDefectKind): List<Row> =
        when (kind) {
            RailDefectKind.TRANSVERSE_FISSURE, RailDefectKind.COMPOUND_FISSURE -> fissureRows

            RailDefectKind.DETAIL_FRACTURE, RailDefectKind.ENGINE_BURN_FRACTURE, RailDefectKind.DEFECTIVE_WELD -> detailFractureRows

            RailDefectKind.HORIZONTAL_SPLIT_HEAD, RailDefectKind.VERTICAL_SPLIT_HEAD, RailDefectKind.SPLIT_WEB,
            RailDefectKind.PIPED_RAIL, RailDefectKind.HEAD_WEB_SEPARATION,
            -> splitRows

            RailDefectKind.BOLT_HOLE_CRACK -> boltHoleRows

            RailDefectKind.BROKEN_BASE -> brokenBaseRows

            RailDefectKind.ORDINARY_BREAK -> listOf(Row(null, null, listOf(r(RemedialActionCode.A), r(RemedialActionCode.E))))

            RailDefectKind.DAMAGED_RAIL -> listOf(Row(null, null, listOf(r(RemedialActionCode.D))))

            RailDefectKind.FLATTENED_RAIL, RailDefectKind.CRUSHED_HEAD -> listOf(Row(null, null, listOf(r(RemedialActionCode.H))))
        }

    /**
     * Remedies for a defect of [kind] with size [value] (percent of head area, or
     * length in sixteenths). [breakOut] marks a break out in the rail head, which
     * calls for remedial action A on split and bolt hole defects.
     */
    public fun remedies(
        kind: RailDefectKind,
        value: Long?,
        breakOut: Boolean = false,
    ): List<RailRemedy> {
        if (breakOut && kind.allowsBreakOut) return listOf(r(RemedialActionCode.A))
        val rows = rowsFor(kind)
        if (kind.sizing == RailSizing.NONE || value == null) {
            return if (kind.sizing == RailSizing.NONE) rows.first().remedies else emptyList()
        }
        val row =
            rows.firstOrNull { row ->
                when (kind.sizing) {
                    RailSizing.PERCENT_HEAD_AREA -> (row.from == null || value >= row.from) && (row.to == null || value < row.to)
                    else -> (row.from == null || value > row.from) && (row.to == null || value <= row.to)
                }
            }
        return row?.remedies ?: emptyList()
    }
}

/** Rail defects named in 213.113(c) and defined in 213.113(d). */
@Serializable
public enum class RailDefectKind(
    public val title: String,
    public val sizing: RailSizing,
    public val allowsBreakOut: Boolean = false,
) {
    TRANSVERSE_FISSURE("Transverse fissure", RailSizing.PERCENT_HEAD_AREA),
    COMPOUND_FISSURE("Compound fissure", RailSizing.PERCENT_HEAD_AREA),
    DETAIL_FRACTURE("Detail fracture", RailSizing.PERCENT_HEAD_AREA),
    ENGINE_BURN_FRACTURE("Engine burn fracture", RailSizing.PERCENT_HEAD_AREA),
    DEFECTIVE_WELD("Defective weld", RailSizing.PERCENT_HEAD_AREA),
    HORIZONTAL_SPLIT_HEAD("Horizontal split head", RailSizing.LENGTH, allowsBreakOut = true),
    VERTICAL_SPLIT_HEAD("Vertical split head", RailSizing.LENGTH, allowsBreakOut = true),
    SPLIT_WEB("Split web", RailSizing.LENGTH, allowsBreakOut = true),
    PIPED_RAIL("Piped rail", RailSizing.LENGTH, allowsBreakOut = true),
    HEAD_WEB_SEPARATION("Head and web separation", RailSizing.LENGTH, allowsBreakOut = true),
    BOLT_HOLE_CRACK("Bolt hole crack", RailSizing.LENGTH, allowsBreakOut = true),
    BROKEN_BASE("Broken base", RailSizing.LENGTH),
    ORDINARY_BREAK("Ordinary break", RailSizing.NONE),
    DAMAGED_RAIL("Damaged rail", RailSizing.NONE),
    FLATTENED_RAIL("Flattened rail", RailSizing.NONE),
    CRUSHED_HEAD("Crushed head", RailSizing.NONE),
}

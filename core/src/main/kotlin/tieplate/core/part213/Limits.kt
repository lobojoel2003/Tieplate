package tieplate.core.part213

import tieplate.core.units.Sixteenths

/**
 * Numeric limits from 49 CFR Part 213 Subparts C and D, transcribed from the
 * eCFR (Title 49, current as of 2026-12-14). Every table cites its section so a
 * reviewer can check it line by line; `docs/regulatory-basis.md` reproduces
 * the source tables.
 *
 * Values are in sixteenths of an inch unless stated otherwise.
 */
public object Limits {
    private fun ftIn(
        feet: Int,
        inches: Int,
        num: Int = 0,
        den: Int = 1,
    ) = Sixteenths.of(feet, inches, num, den)

    private fun inch(
        inches: Int,
        num: Int = 0,
        den: Int = 1,
    ) = Sixteenths.of(0, inches, num, den)

    /** 213.53(b): minimum gage for every class of track (excepted track: not applicable). */
    public val gageMin: Sixteenths = ftIn(4, 8)

    /** 213.53(b) and 213.4(e)(4): maximum gage by class. */
    public fun gageMax(c: TrackClass): Sixteenths =
        when (c) {
            TrackClass.EXCEPTED -> ftIn(4, 10, 1, 4)
            TrackClass.CLASS_1 -> ftIn(4, 10)
            TrackClass.CLASS_2, TrackClass.CLASS_3 -> ftIn(4, 9, 3, 4)
            TrackClass.CLASS_4, TrackClass.CLASS_5 -> ftIn(4, 9, 1, 2)
        }

    /** 213.55(a): tangent track, deviation of the mid-offset from a 62-foot line. */
    public fun alinementTangent62(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> inch(5)
            TrackClass.CLASS_2 -> inch(3)
            TrackClass.CLASS_3 -> inch(1, 3, 4)
            TrackClass.CLASS_4 -> inch(1, 1, 2)
            TrackClass.CLASS_5 -> inch(0, 3, 4)
        }

    /** 213.55(a): curved track, deviation of the mid-ordinate from a 31-foot chord (N/A for Classes 1 and 2). */
    public fun alinementCurve31(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED, TrackClass.CLASS_1, TrackClass.CLASS_2 -> null
            TrackClass.CLASS_3 -> inch(1, 1, 4)
            TrackClass.CLASS_4 -> inch(1)
            TrackClass.CLASS_5 -> inch(0, 1, 2)
        }

    /** 213.55(a): curved track, deviation of the mid-ordinate from a 62-foot chord. */
    public fun alinementCurve62(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> inch(5)
            TrackClass.CLASS_2 -> inch(3)
            TrackClass.CLASS_3 -> inch(1, 3, 4)
            TrackClass.CLASS_4 -> inch(1, 1, 2)
            TrackClass.CLASS_5 -> inch(0, 5, 8)
        }

    /** 213.63(a): deviation from uniform profile on either rail at the mid-ordinate of a 62-foot chord. */
    public fun profile62(c: TrackClass): Sixteenths? = surfaceRow(c, inch(3), inch(2, 3, 4), inch(2, 1, 4), inch(2), inch(1, 1, 4))

    /** 213.63(a): deviation from zero crosslevel on tangent, or reverse elevation on curves. */
    public fun crosslevel(c: TrackClass): Sixteenths? = surfaceRow(c, inch(3), inch(2), inch(1, 3, 4), inch(1, 1, 4), inch(1))

    /** 213.63(a): difference in crosslevel between any two points less than 62 feet apart (warp). */
    public fun warp62(c: TrackClass): Sixteenths? = surfaceRow(c, inch(3), inch(2, 1, 4), inch(2), inch(1, 3, 4), inch(1, 1, 2))

    /**
     * 213.63(a) footnote *: variation in crosslevel on spirals per 31 feet, where an engineering
     * decision made before June 22, 1998 applies.
     */
    public fun spiralWarp31(c: TrackClass): Sixteenths? = surfaceRow(c, inch(2), inch(1, 3, 4), inch(1, 1, 4), inch(1), inch(0, 3, 4))

    private fun surfaceRow(
        c: TrackClass,
        c1: Sixteenths,
        c2: Sixteenths,
        c3: Sixteenths,
        c4: Sixteenths,
        c5: Sixteenths,
    ) = when (c) {
        TrackClass.EXCEPTED -> null
        TrackClass.CLASS_1 -> c1
        TrackClass.CLASS_2 -> c2
        TrackClass.CLASS_3 -> c3
        TrackClass.CLASS_4 -> c4
        TrackClass.CLASS_5 -> c5
    }

    /**
     * 213.109(b)(4): minimum non-defective crossties per 39-foot segment.
     * [sharpCurveOrTurnout] selects the "turnouts and curved track greater than 2 degrees" column.
     */
    public fun crosstiesPer39Ft(
        c: TrackClass,
        sharpCurveOrTurnout: Boolean,
    ): Int? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> if (sharpCurveOrTurnout) 6 else 5
            TrackClass.CLASS_2 -> if (sharpCurveOrTurnout) 9 else 8
            TrackClass.CLASS_3 -> if (sharpCurveOrTurnout) 10 else 8
            TrackClass.CLASS_4, TrackClass.CLASS_5 -> if (sharpCurveOrTurnout) 14 else 12
        }

    /** 213.115: rail end mismatch on the tread of the rail ends. */
    public fun mismatchTread(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1, TrackClass.CLASS_2 -> inch(0, 1, 4)
            TrackClass.CLASS_3 -> inch(0, 3, 16)
            TrackClass.CLASS_4, TrackClass.CLASS_5 -> inch(0, 1, 8)
        }

    /** 213.115: rail end mismatch on the gage side of the rail ends. */
    public fun mismatchGageSide(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> inch(0, 1, 4)
            TrackClass.CLASS_2, TrackClass.CLASS_3 -> inch(0, 3, 16)
            TrackClass.CLASS_4, TrackClass.CLASS_5 -> inch(0, 1, 8)
        }

    /** 213.121(d): minimum bolts per rail at each joint in conventional jointed track. */
    public fun boltsPerRailEnd(c: TrackClass): Int? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> 1
            else -> 2
        }

    /** 213.143(a): guard check gage may not be less than. */
    public fun guardCheckMin(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> ftIn(4, 6, 1, 8)
            TrackClass.CLASS_2 -> ftIn(4, 6, 1, 4)
            TrackClass.CLASS_3, TrackClass.CLASS_4 -> ftIn(4, 6, 3, 8)
            TrackClass.CLASS_5 -> ftIn(4, 6, 1, 2)
        }

    /** 213.143(a): guard face gage may not be more than. */
    public fun guardFaceMax(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> ftIn(4, 5, 1, 4)
            TrackClass.CLASS_2, TrackClass.CLASS_3, TrackClass.CLASS_4 -> ftIn(4, 5, 1, 8)
            TrackClass.CLASS_5 -> ftIn(4, 5)
        }

    /** 213.137(a): minimum frog flangeway depth. */
    public fun frogFlangewayDepthMin(c: TrackClass): Sixteenths? =
        when (c) {
            TrackClass.EXCEPTED -> null
            TrackClass.CLASS_1 -> inch(1, 3, 8)
            else -> inch(1, 1, 2)
        }

    /** 213.133(c): minimum flangeway width at turnouts and track crossings, every class. */
    public val flangewayWidthMin: Sixteenths = inch(1, 1, 2)

    /** 213.137(b): frog point chipped, broken or worn more than 5/8 inch down and 6 inches back. */
    public val frogPointWearDepth: Sixteenths = inch(0, 5, 8)

    /** 213.137(c): frog tread worn more than 3/8 inch below original contour. */
    public val frogTreadWear: Sixteenths = inch(0, 3, 8)

    /** Speed cap when a frog exceeds the 213.137(b) or (c) wear limit. */
    public const val FROG_WEAR_SPEED_MPH: Int = 10

    /** 213.141(a): raised guard on a self-guarded frog worn more than 3/8 inch. */
    public val selfGuardedFrogWear: Sixteenths = inch(0, 3, 8)

    /** 213.123(a): Classes 3–5 with timber ties need tie plates on at least 8 of any 10 consecutive ties. */
    public const val TIE_PLATES_PER_10_TIES_MIN: Int = 8
}

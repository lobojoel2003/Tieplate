package tieplate.core.part213

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * FRA classes of track and their maximum operating speeds, 49 CFR 213.9(a).
 *
 * Classes 6 and above (Subpart G) are high-speed track and are out of scope
 * for short lines, so Tieplate covers Excepted track through Class 5.
 */
@Serializable
public enum class TrackClass(
    public val label: String,
    public val rank: Int,
    public val maxFreightMph: Int,
    public val maxPassengerMph: Int?,
) {
    @SerialName("EXCEPTED")
    EXCEPTED("Excepted", 0, 10, null),

    @SerialName("1")
    CLASS_1("Class 1", 1, 10, 15),

    @SerialName("2")
    CLASS_2("Class 2", 2, 25, 30),

    @SerialName("3")
    CLASS_3("Class 3", 3, 40, 60),

    @SerialName("4")
    CLASS_4("Class 4", 4, 60, 80),

    @SerialName("5")
    CLASS_5("Class 5", 5, 80, 90),
    ;

    /** The ordinary classes, highest first. Excepted track is a designation, never a fallback. */
    public companion object {
        public val numbered: List<TrackClass> = listOf(CLASS_5, CLASS_4, CLASS_3, CLASS_2, CLASS_1)

        public fun fromRank(rank: Int): TrackClass = entries.first { it.rank == rank }

        public fun parse(text: String): TrackClass? {
            val t =
                text
                    .trim()
                    .uppercase()
                    .removePrefix("CLASS")
                    .trim()
            return when (t) {
                "EXCEPTED", "X", "E", "0" -> EXCEPTED
                "1" -> CLASS_1
                "2" -> CLASS_2
                "3" -> CLASS_3
                "4" -> CLASS_4
                "5" -> CLASS_5
                else -> null
            }
        }
    }
}

/** Track types as 213.233(c) distinguishes them. */
@Serializable
public enum class TrackType(
    public val label: String,
    public val isMainOrSiding: Boolean,
) {
    MAIN("Main track", true),
    SIDING("Siding", true),
    YARD("Yard track", false),
    INDUSTRY("Industry track", false),
    OTHER("Other track", false),
}

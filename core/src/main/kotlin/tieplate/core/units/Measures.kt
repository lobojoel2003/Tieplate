package tieplate.core.units

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A length stored as a whole number of sixteenths of an inch.
 *
 * Track geometry is measured and regulated in fractions of an inch, so an
 * integer count of sixteenths keeps every comparison exact and keeps signed
 * records free of floating point.
 */
@JvmInline
@Serializable
public value class Sixteenths(
    public val value: Int,
) : Comparable<Sixteenths> {
    override fun compareTo(other: Sixteenths): Int = value.compareTo(other.value)

    public val inches: Double get() = value / 16.0

    /** Formats as feet and inches when 12 inches or more, e.g. `4′ 9¾″`, otherwise `1⅛″`. */
    public fun format(): String {
        val sign = if (value < 0) "−" else ""
        val total = abs(value)
        val feet = total / (16 * 12)
        val rest = total - feet * 16 * 12
        val whole = rest / 16
        val num = rest % 16
        val glyph = fractionGlyph(num)
        val inchPart =
            when {
                num == 0 -> "$whole″"
                glyph != null -> if (whole == 0) "$glyph″" else "$whole$glyph″"
                whole == 0 -> "$num⁄16″"
                else -> "$whole $num⁄16″"
            }
        return if (feet > 0) "$sign$feet′ $inchPart" else "$sign$inchPart"
    }

    /** Plain ASCII inches with a fraction, e.g. `57 3/4`. Used in CSV and PDF exports. */
    public fun formatAscii(): String {
        val sign = if (value < 0) "-" else ""
        val total = abs(value)
        val whole = total / 16
        val num = total % 16
        if (num == 0) return "$sign$whole"
        val g = gcd(num, 16)
        val frac = "${num / g}/${16 / g}"
        return if (whole == 0) "$sign$frac" else "$sign$whole $frac"
    }

    override fun toString(): String = format()

    public companion object {
        public fun ofInches(inches: Double): Sixteenths = Sixteenths((inches * 16).roundToLong().toInt())

        public fun of(
            feet: Int = 0,
            inches: Int = 0,
            numerator: Int = 0,
            denominator: Int = 1,
        ): Sixteenths {
            require(denominator in listOf(1, 2, 4, 8, 16)) { "Denominator must be 1, 2, 4, 8 or 16" }
            return Sixteenths(feet * 12 * 16 + inches * 16 + numerator * (16 / denominator))
        }

        /**
         * Parses what an inspector types: `57.75`, `57 3/4`, `57-3/4`, `4'9-3/4"`, `4' 9 3/4`,
         * `3/8`, `1 1/2`. Results are rounded to the nearest sixteenth.
         */
        public fun parse(text: String): Sixteenths? {
            val t =
                text
                    .trim()
                    .replace('′', '\'')
                    .replace('″', '"')
                    .replace('’', '\'')
                    .replace('”', '"')
                    .replace("¼", " 1/4")
                    .replace("½", " 1/2")
                    .replace("¾", " 3/4")
                    .replace("⅛", " 1/8")
                    .replace("⅜", " 3/8")
                    .replace("⅝", " 5/8")
                    .replace("⅞", " 7/8")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            if (t.isEmpty()) return null
            val feetMatch = Regex("""^(-?\d+)\s*'\s*(.*)$""").find(t)
            val (feet, rest) =
                if (feetMatch != null) {
                    feetMatch.groupValues[1].toInt() to feetMatch.groupValues[2]
                } else {
                    0 to t
                }
            val inches = parseInches(rest.removeSuffix("\"").trim()) ?: if (rest.isBlank()) 0.0 else return null
            val total = feet * 12.0 + inches
            return ofInches(total)
        }

        private fun parseInches(s: String): Double? {
            if (s.isEmpty()) return null
            s.toDoubleOrNull()?.let { return it }
            val mixed = Regex("""^(-?\d+)[\s-]+(\d+)\s*/\s*(\d+)$""").find(s)
            if (mixed != null) {
                val (w, n, d) = mixed.destructured
                if (d.toInt() == 0) return null
                val whole = w.toDouble()
                val frac = n.toDouble() / d.toDouble()
                return if (whole < 0) whole - frac else whole + frac
            }
            val frac = Regex("""^(\d+)\s*/\s*(\d+)$""").find(s)
            if (frac != null) {
                val (n, d) = frac.destructured
                if (d.toInt() == 0) return null
                return n.toDouble() / d.toDouble()
            }
            return null
        }

        private fun gcd(
            a: Int,
            b: Int,
        ): Int = if (b == 0) a else gcd(b, a % b)

        private fun fractionGlyph(sixteenths: Int): String? =
            when (sixteenths) {
                2 -> "⅛"
                4 -> "¼"
                6 -> "⅜"
                8 -> "½"
                10 -> "⅝"
                12 -> "¾"
                14 -> "⅞"
                else -> null
            }
    }
}

/**
 * A milepost stored in thousandths of a mile (MP 12.345 is 12345).
 *
 * Railroad mileposts are calibrated labels rather than exact distances, so
 * Tieplate treats them as their own unit and never converts them to feet
 * without the line's calibration table.
 */
@JvmInline
@Serializable
public value class Milepost(
    public val thousandths: Long,
) : Comparable<Milepost> {
    override fun compareTo(other: Milepost): Int = thousandths.compareTo(other.thousandths)

    public val miles: Double get() = thousandths / 1000.0

    public fun format(decimals: Int = 2): String {
        require(decimals in 0..3)
        val scale =
            when (decimals) {
                0 -> 1000L
                1 -> 100L
                2 -> 10L
                else -> 1L
            }
        val rounded = Math.floorDiv(thousandths + scale / 2, scale) * scale
        val whole = Math.floorDiv(rounded, 1000L)
        val frac = Math.floorMod(rounded, 1000L)
        if (decimals == 0) return whole.toString()
        val digits = frac.toString().padStart(3, '0').take(decimals)
        return "$whole.$digits"
    }

    override fun toString(): String = "MP ${format(3)}"

    public operator fun plus(other: Milepost): Milepost = Milepost(thousandths + other.thousandths)

    public operator fun minus(other: Milepost): Milepost = Milepost(thousandths - other.thousandths)

    public companion object {
        public fun of(miles: Double): Milepost = Milepost((miles * 1000).roundToLong())

        public fun parse(text: String): Milepost? =
            text
                .trim()
                .removePrefix("MP")
                .trim()
                .toDoubleOrNull()
                ?.let { of(it) }
    }
}

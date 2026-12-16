package tieplate.core.lrs

import kotlinx.serialization.Serializable
import tieplate.core.units.Milepost
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A WGS 84 position in decimal degrees. */
@Serializable
public data class GeoPoint(
    val lat: Double,
    val lon: Double,
) {
    init {
        require(lat in -90.0..90.0) { "lat out of range: $lat" }
        require(lon in -180.0..180.0) { "lon out of range: $lon" }
    }

    /** Latitude in microdegrees, the integer form used inside signed records. */
    val latE6: Long get() = Math.round(lat * 1e6)
    val lonE6: Long get() = Math.round(lon * 1e6)

    public companion object {
        public fun ofE6(
            latE6: Long,
            lonE6: Long,
        ): GeoPoint = GeoPoint(latE6 / 1e6, lonE6 / 1e6)
    }
}

/**
 * A known milepost at a distance along the line. Real mileposts are seldom
 * exactly 5,280 feet apart, so each line carries its own calibration and
 * positions between calibration points are interpolated linearly.
 */
@Serializable
public data class CalibrationPoint(
    val distanceMeters: Double,
    val milepost: Milepost,
)

/** A railroad line: its centerline and its milepost calibration. */
@Serializable
public data class LineGeometry(
    val id: String,
    val name: String,
    val points: List<GeoPoint>,
    val calibration: List<CalibrationPoint>,
) {
    init {
        require(points.size >= 2) { "A line needs at least two points" }
        require(calibration.isNotEmpty()) { "A line needs at least one calibration point" }
    }
}

/** Which side of the track a point lies on, looking toward increasing mileposts. */
@Serializable
public enum class Side { LEFT, RIGHT, ON }

/** The result of projecting a position onto a line. */
@Serializable
public data class LinearLocation(
    val lineId: String,
    val milepost: Milepost,
    val distanceAlongMeters: Double,
    /** Perpendicular distance from the centerline. */
    val offsetMeters: Double,
    val side: Side,
    val snapped: GeoPoint,
)

/**
 * Linear referencing on a spherical earth (radius [EARTH_RADIUS_M], the same
 * sphere PostGIS uses for `geography` with `use_spheroid = false`), so the app
 * and the server's PostGIS functions agree to within centimetres.
 */
public class LinearReferencer(
    public val line: LineGeometry,
) {
    private val pts = line.points
    private val cumulative: DoubleArray =
        DoubleArray(pts.size).also { acc ->
            for (i in 1 until pts.size) acc[i] = acc[i - 1] + distance(pts[i - 1], pts[i])
        }
    private val cal: List<CalibrationPoint> = line.calibration.sortedBy { it.distanceMeters }

    init {
        require(cal.zipWithNext().all { (a, b) -> b.milepost > a.milepost && b.distanceMeters > a.distanceMeters }) {
            "Calibration must increase in both distance and milepost"
        }
    }

    public val lengthMeters: Double get() = cumulative.last()

    public val startMilepost: Milepost get() = milepostAt(0.0)
    public val endMilepost: Milepost get() = milepostAt(lengthMeters)

    /** The milepost at [distance] meters from the start of the line. */
    public fun milepostAt(distance: Double): Milepost {
        if (cal.size == 1) {
            val c = cal[0]
            return Milepost(c.milepost.thousandths + Math.round((distance - c.distanceMeters) / METERS_PER_MILE * 1000))
        }
        val (a, b) = bracket(distance) { it.distanceMeters }
        val t = (distance - a.distanceMeters) / (b.distanceMeters - a.distanceMeters)
        val mp = a.milepost.thousandths + t * (b.milepost.thousandths - a.milepost.thousandths)
        return Milepost(Math.round(mp))
    }

    /** The distance along the line, in meters, of milepost [mp]. */
    public fun distanceAt(mp: Milepost): Double {
        if (cal.size == 1) {
            val c = cal[0]
            return c.distanceMeters + (mp.thousandths - c.milepost.thousandths) / 1000.0 * METERS_PER_MILE
        }
        val (a, b) = bracket(mp.thousandths.toDouble()) { it.milepost.thousandths.toDouble() }
        val t = (mp.thousandths - a.milepost.thousandths).toDouble() / (b.milepost.thousandths - a.milepost.thousandths)
        return a.distanceMeters + t * (b.distanceMeters - a.distanceMeters)
    }

    private inline fun bracket(
        x: Double,
        key: (CalibrationPoint) -> Double,
    ): Pair<CalibrationPoint, CalibrationPoint> =
        when (val idx = cal.indexOfFirst { key(it) >= x }) {
            // Beyond the last calibration point: extrapolate with the last pair.
            -1 -> cal[cal.size - 2] to cal[cal.size - 1]

            // Before the first: extrapolate with the first pair.
            0 -> cal[0] to cal[1]

            else -> cal[idx - 1] to cal[idx]
        }

    /** The position at [distance] meters along the line, clamped to its ends. */
    public fun pointAtDistance(distance: Double): GeoPoint {
        val d = distance.coerceIn(0.0, lengthMeters)
        var i = cumulative.indexOfFirst { it >= d }
        if (i <= 0) return pts[0]
        if (i == -1) i = pts.size - 1
        val segLen = cumulative[i] - cumulative[i - 1]
        val t = if (segLen == 0.0) 0.0 else (d - cumulative[i - 1]) / segLen
        return interpolate(pts[i - 1], pts[i], t)
    }

    public fun pointAt(mp: Milepost): GeoPoint = pointAtDistance(distanceAt(mp))

    /** The centerline between two mileposts, in milepost order. */
    public fun slice(
        from: Milepost,
        to: Milepost,
    ): List<GeoPoint> {
        val d1 = distanceAt(minOf(from, to)).coerceIn(0.0, lengthMeters)
        val d2 = distanceAt(maxOf(from, to)).coerceIn(0.0, lengthMeters)
        val out = ArrayList<GeoPoint>()
        out += pointAtDistance(d1)
        for (i in pts.indices) if (cumulative[i] > d1 && cumulative[i] < d2) out += pts[i]
        out += pointAtDistance(d2)
        return out
    }

    /** Projects [p] onto the line and returns its milepost and offset. */
    public fun locate(p: GeoPoint): LinearLocation {
        var best = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestSnap = pts[0]
        var bestCross = 0.0
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            // Local equirectangular frame centred on the segment: accurate for track-length segments.
            val lat0 = Math.toRadians((a.lat + b.lat) / 2)
            val k = cos(lat0)
            val bx = Math.toRadians(b.lon - a.lon) * k
            val by = Math.toRadians(b.lat - a.lat)
            val px = Math.toRadians(p.lon - a.lon) * k
            val py = Math.toRadians(p.lat - a.lat)
            val len2 = bx * bx + by * by
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val snap = interpolate(a, b, t)
            val dist = distance(p, snap)
            if (dist < best) {
                best = dist
                bestAlong = cumulative[i - 1] + t * (cumulative[i] - cumulative[i - 1])
                bestSnap = snap
                bestCross = bx * py - by * px
            }
        }
        val side =
            when {
                best < SIDE_TOLERANCE_M -> Side.ON
                bestCross > 0 -> Side.LEFT
                else -> Side.RIGHT
            }
        return LinearLocation(line.id, milepostAt(bestAlong), bestAlong, best, side, bestSnap)
    }

    public companion object {
        /** Mean earth radius used by PostGIS for spherical geography calculations. */
        public const val EARTH_RADIUS_M: Double = 6_371_008.7714
        public const val METERS_PER_MILE: Double = 1609.344
        private const val SIDE_TOLERANCE_M = 0.5

        /** Great-circle distance in meters. */
        public fun distance(
            a: GeoPoint,
            b: GeoPoint,
        ): Double {
            val phi1 = Math.toRadians(a.lat)
            val phi2 = Math.toRadians(b.lat)
            val dPhi = phi2 - phi1
            val dLambda = Math.toRadians(b.lon - a.lon)
            val h = sin(dPhi / 2) * sin(dPhi / 2) + cos(phi1) * cos(phi2) * sin(dLambda / 2) * sin(dLambda / 2)
            return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }

        /** Point a fraction [t] along the great circle from [a] to [b]. */
        public fun interpolate(
            a: GeoPoint,
            b: GeoPoint,
            t: Double,
        ): GeoPoint {
            if (t <= 0.0) return a
            if (t >= 1.0) return b
            val phi1 = Math.toRadians(a.lat)
            val lambda1 = Math.toRadians(a.lon)
            val phi2 = Math.toRadians(b.lat)
            val lambda2 = Math.toRadians(b.lon)
            val delta = distance(a, b) / EARTH_RADIUS_M
            if (delta < 1e-12) return a
            val sA = sin((1 - t) * delta) / sin(delta)
            val sB = sin(t * delta) / sin(delta)
            val x = sA * cos(phi1) * cos(lambda1) + sB * cos(phi2) * cos(lambda2)
            val y = sA * cos(phi1) * sin(lambda1) + sB * cos(phi2) * sin(lambda2)
            val z = sA * sin(phi1) + sB * sin(phi2)
            return GeoPoint(Math.toDegrees(atan2(z, sqrt(x * x + y * y))), Math.toDegrees(atan2(y, x)))
        }

        /** Initial bearing from [a] to [b] in degrees clockwise from north. */
        public fun bearing(
            a: GeoPoint,
            b: GeoPoint,
        ): Double {
            val phi1 = Math.toRadians(a.lat)
            val phi2 = Math.toRadians(b.lat)
            val dLambda = Math.toRadians(b.lon - a.lon)
            val y = sin(dLambda) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
            return (Math.toDegrees(atan2(y, x)) + 360) % 360
        }
    }
}

/** Several lines: finds which one a GPS fix belongs to. */
public class LineNetwork(
    lines: List<LineGeometry>,
) {
    public val referencers: List<LinearReferencer> = lines.map { LinearReferencer(it) }

    /** The nearest line within [maxOffsetMeters], or null when the fix is off the railroad. */
    public fun locate(
        p: GeoPoint,
        maxOffsetMeters: Double = 75.0,
    ): LinearLocation? =
        referencers
            .map { it.locate(p) }
            .filter { it.offsetMeters <= maxOffsetMeters }
            .minByOrNull { it.offsetMeters }

    public fun referencer(lineId: String): LinearReferencer? = referencers.firstOrNull { it.line.id == lineId }
}

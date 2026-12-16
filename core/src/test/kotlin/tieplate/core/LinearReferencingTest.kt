package tieplate.core

import tieplate.core.demo.DemoRailroad
import tieplate.core.lrs.CalibrationPoint
import tieplate.core.lrs.GeoPoint
import tieplate.core.lrs.LineGeometry
import tieplate.core.lrs.LineNetwork
import tieplate.core.lrs.LinearReferencer
import tieplate.core.lrs.Side
import tieplate.core.units.Milepost
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinearReferencingTest {
    private val bluff = LinearReferencer(DemoRailroad.bluffSubdivision)

    @Test
    fun `great circle distance is right for a known pair`() {
        // One degree of latitude on the PostGIS sphere.
        val d = LinearReferencer.distance(GeoPoint(40.0, -100.0), GeoPoint(41.0, -100.0))
        assertEquals(111_195.08, d, 0.05)
    }

    @Test
    fun `calibration maps both ways`() {
        val start = bluff.startMilepost
        val end = bluff.endMilepost
        assertEquals(Milepost(0), start)
        assertEquals(Milepost(20_125), end)
        for (mp in listOf(0L, 1_000L, 4_380L, 9_140L, 17_465L, 20_125L)) {
            val back = bluff.milepostAt(bluff.distanceAt(Milepost(mp)))
            assertEquals(mp, back.thousandths, "MP $mp")
        }
    }

    @Test
    fun `a point on the line locates to its milepost`() {
        for (mp in listOf(250L, 4_380L, 11_600L, 19_990L)) {
            val p = bluff.pointAt(Milepost(mp))
            val loc = bluff.locate(p)
            assertTrue(abs(loc.milepost.thousandths - mp) <= 1, "MP $mp located at ${loc.milepost}")
            assertTrue(loc.offsetMeters < 0.5)
        }
    }

    @Test
    fun `offsets are measured and sided`() {
        // A point 20 m north of a line heading roughly east-north-east lies on its left.
        val on = bluff.pointAt(Milepost(1_000))
        val north = GeoPoint(on.lat + 20.0 / 111_195.0, on.lon)
        val loc = bluff.locate(north)
        assertEquals(Side.LEFT, loc.side)
        assertTrue(loc.offsetMeters in 15.0..21.0, "offset ${loc.offsetMeters}")
        assertTrue(abs(loc.milepost.thousandths - 1_000) < 10)
    }

    @Test
    fun `network picks the nearest line and rejects fixes off the railroad`() {
        val net = LineNetwork(DemoRailroad.reference.lines)
        val onSpur = LinearReferencer(DemoRailroad.merriwellSpurLine).pointAt(Milepost(3_000))
        assertEquals(DemoRailroad.SPUR_LINE_ID, net.locate(onSpur)!!.lineId)
        assertNull(net.locate(GeoPoint(onSpur.lat + 0.05, onSpur.lon)))
        assertNotNull(net.referencer(DemoRailroad.BLUFF_LINE_ID))
    }

    @Test
    fun `slices run between mileposts`() {
        val slice = bluff.slice(Milepost(6_500), Milepost(11_600))
        val length = slice.zipWithNext().sumOf { (a, b) -> LinearReferencer.distance(a, b) }
        val expected = bluff.distanceAt(Milepost(11_600)) - bluff.distanceAt(Milepost(6_500))
        assertEquals(expected, length, 1.0)
    }

    @Test
    fun `a single calibration point uses statute miles`() {
        val line =
            LineGeometry(
                "t",
                "Test",
                listOf(GeoPoint(40.0, -100.0), GeoPoint(40.0, -99.9)),
                listOf(CalibrationPoint(0.0, Milepost(100_000))),
            )
        val r = LinearReferencer(line)
        assertEquals(Milepost(101_000), r.milepostAt(LinearReferencer.METERS_PER_MILE))
    }
}

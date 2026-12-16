package tieplate.core

import tieplate.core.units.Milepost
import tieplate.core.units.Sixteenths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MeasuresTest {
    @Test
    fun `parses the ways inspectors write gage`() {
        val expected = Sixteenths.of(4, 9, 3, 4)
        listOf("4'9-3/4\"", "4' 9 3/4", "4′ 9¾″", "57.75", "57 3/4", "57-3/4").forEach {
            assertEquals(expected, Sixteenths.parse(it), it)
        }
        assertEquals(Sixteenths(6), Sixteenths.parse("3/8"))
        assertEquals(Sixteenths(24), Sixteenths.parse("1 1/2"))
        assertEquals(Sixteenths.of(4, 8), Sixteenths.parse("4'8\""))
        assertNull(Sixteenths.parse("abc"))
        assertNull(Sixteenths.parse(""))
        assertNull(Sixteenths.parse("1/0"))
    }

    @Test
    fun `formats feet inches and fractions`() {
        assertEquals("4′ 9¾″", Sixteenths.of(4, 9, 3, 4).format())
        assertEquals("4′ 10¼″", Sixteenths.of(4, 10, 1, 4).format())
        assertEquals("1¾″", Sixteenths.of(0, 1, 3, 4).format())
        assertEquals("⅝″", Sixteenths(10).format())
        assertEquals("3⁄16″", Sixteenths(3).format())
        assertEquals("1 3⁄16″", Sixteenths(19).format())
        assertEquals("2″", Sixteenths(32).format())
        assertEquals("57 3/4", Sixteenths.of(4, 9, 3, 4).formatAscii())
        assertEquals("3/16", Sixteenths(3).formatAscii())
    }

    @Test
    fun `mileposts round and format`() {
        assertEquals("12.35", Milepost(12_345).format(2))
        assertEquals("12.345", Milepost(12_345).format(3))
        assertEquals("0.00", Milepost(4).format(2))
        assertEquals("MP 12.345", Milepost(12_345).toString())
        assertEquals(Milepost(12_345), Milepost.parse("MP 12.345"))
        assertEquals(Milepost(9_140), Milepost.of(9.14))
    }
}

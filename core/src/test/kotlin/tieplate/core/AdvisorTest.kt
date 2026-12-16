package tieplate.core

import tieplate.core.part213.AdviceRequest
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.DefectGroup
import tieplate.core.part213.Limits
import tieplate.core.part213.RailDefectKind
import tieplate.core.part213.RailDefectTable
import tieplate.core.part213.RemedialActionCode
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialType
import tieplate.core.part213.Severity
import tieplate.core.part213.TrackClass
import tieplate.core.units.Sixteenths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdvisorTest {
    private fun advise(
        code: String,
        c: TrackClass,
        value: Long? = null,
        sharp: Boolean = false,
        breakOut: Boolean = false,
    ) = RemedialAdvisor.advise(AdviceRequest(DefectCatalog[code], c, value, sharp, breakOut))

    private fun inches(text: String) = Sixteenths.parse(text)!!.value.toLong()

    @Test
    fun `gage table matches 213_53`() {
        assertEquals(Sixteenths.of(4, 10), Limits.gageMax(TrackClass.CLASS_1))
        assertEquals(Sixteenths.of(4, 9, 3, 4), Limits.gageMax(TrackClass.CLASS_2))
        assertEquals(Sixteenths.of(4, 9, 3, 4), Limits.gageMax(TrackClass.CLASS_3))
        assertEquals(Sixteenths.of(4, 9, 1, 2), Limits.gageMax(TrackClass.CLASS_4))
        assertEquals(Sixteenths.of(4, 10, 1, 4), Limits.gageMax(TrackClass.EXCEPTED))
        assertEquals(Sixteenths.of(4, 8), Limits.gageMin)
    }

    @Test
    fun `wide gage on class 3 drops the segment to class 1`() {
        val a = advise("GAGE_WIDE", TrackClass.CLASS_3, inches("4' 9 7/8"))
        assertFalse(a.compliant)
        assertEquals(TrackClass.CLASS_1, a.meetsClass)
        assertEquals(10, a.maxFreightMph)
        assertEquals(15, a.maxPassengerMph)
        assertEquals(Severity.RESTRICTED, a.severity)
        assertTrue(a.headline.startsWith("Exceeds Class 3 limit 4′ 9¾″ by ⅛″"), a.headline)
        assertEquals(RemedialType.RECLASSIFIED, a.options.first().type)
    }

    @Test
    fun `gage at the limit is compliant`() {
        assertTrue(advise("GAGE_WIDE", TrackClass.CLASS_4, inches("4' 9 1/2")).compliant)
        assertFalse(advise("GAGE_WIDE", TrackClass.CLASS_4, inches("4' 9 9/16")).compliant)
    }

    @Test
    fun `gage beyond class 1 offers the 213_9(b) thirty-day option`() {
        val a = advise("GAGE_WIDE", TrackClass.CLASS_2, inches("4' 10 1/8"))
        assertNull(a.meetsClass)
        assertEquals(Severity.STOP, a.severity)
        assertTrue(a.options.any { it.type == RemedialType.CLASS_1_30_DAY })
    }

    @Test
    fun `tight gage fails every class`() {
        val a = advise("GAGE_TIGHT", TrackClass.CLASS_1, inches("4' 7 7/8"))
        assertFalse(a.compliant)
        assertNull(a.meetsClass)
    }

    @Test
    fun `excepted track only enforces the 213_4 gage limit`() {
        assertTrue(advise("GAGE_WIDE", TrackClass.EXCEPTED, inches("4' 10 1/4")).compliant)
        assertFalse(advise("GAGE_WIDE", TrackClass.EXCEPTED, inches("4' 10 3/8")).compliant)
        val warp = advise("WARP", TrackClass.EXCEPTED, inches("4"))
        assertTrue(warp.compliant)
        assertEquals(10, warp.maxFreightMph)
    }

    @Test
    fun `31 ft curve alinement is not applicable to classes 1 and 2`() {
        assertTrue(advise("ALINEMENT_CURVE_31", TrackClass.CLASS_2, inches("4")).compliant)
        val c4 = advise("ALINEMENT_CURVE_31", TrackClass.CLASS_4, inches("1 1/8"))
        assertEquals(TrackClass.CLASS_3, c4.meetsClass)
        assertEquals(40, c4.maxFreightMph)
    }

    @Test
    fun `surface limits by class`() {
        val warp = advise("WARP", TrackClass.CLASS_3, inches("2 1/8"))
        assertEquals(TrackClass.CLASS_2, warp.meetsClass)
        assertEquals(25, warp.maxFreightMph)
        val xl = advise("CROSSLEVEL", TrackClass.CLASS_5, inches("1"))
        assertTrue(xl.compliant)
        val profile = advise("PROFILE", TrackClass.CLASS_3, inches("2 1/2"))
        assertEquals(TrackClass.CLASS_2, profile.meetsClass)
    }

    @Test
    fun `crossties use the curve and turnout column`() {
        // Class 3: 8 on tangent, 10 on sharp curves and turnouts (213.109(b)(4)).
        assertTrue(advise("CROSSTIES", TrackClass.CLASS_3, 8).compliant)
        val sharp = advise("CROSSTIES", TrackClass.CLASS_3, 8, sharp = true)
        assertFalse(sharp.compliant)
        assertEquals(TrackClass.CLASS_1, sharp.meetsClass)
        assertEquals(TrackClass.CLASS_2, advise("CROSSTIES", TrackClass.CLASS_3, 9, sharp = true).meetsClass)
    }

    @Test
    fun `conditions fall back to the class that allows them`() {
        val torch = advise("TORCH_CUT_RAIL_END", TrackClass.CLASS_4)
        assertEquals(TrackClass.CLASS_2, torch.meetsClass)
        assertEquals(25, torch.maxFreightMph)
        assertTrue(advise("TORCH_CUT_RAIL_END", TrackClass.CLASS_2).compliant)
        val center = advise("JOINT_BAR_CENTER_CRACK", TrackClass.CLASS_1)
        assertEquals(Severity.STOP, center.severity)
    }

    @Test
    fun `worn frog point is a 10 mph slow order`() {
        val a = advise("FROG_POINT_WORN", TrackClass.CLASS_3, inches("3/4"))
        assertEquals(10, a.maxFreightMph)
        assertEquals(RemedialType.SLOW_ORDER, a.options.first().type)
        assertTrue(advise("FROG_POINT_WORN", TrackClass.CLASS_3, inches("5/8")).compliant)
    }

    @Test
    fun `narrow flangeway must be repaired on any class`() {
        val a = advise("FLANGEWAY_WIDTH", TrackClass.CLASS_1, inches("1 3/8"))
        assertEquals(Severity.STOP, a.severity)
    }

    @Test
    fun `rail defects follow the 213_113 table`() {
        val df2 = advise("RAIL_DETAIL_FRACTURE", TrackClass.CLASS_2, 15)
        assertTrue(df2.needsReview)
        assertEquals(
            listOf(RemedialActionCode.C),
            df2.options
                .first()
                .railRemedy!!
                .codes,
        )
        // Note C sets 30 mph only on Classes 3 through 5.
        assertNull(df2.maxFreightMph)
        assertEquals(30, advise("RAIL_DETAIL_FRACTURE", TrackClass.CLASS_4, 15).maxFreightMph)

        val tf = advise("RAIL_TRANSVERSE_FISSURE", TrackClass.CLASS_3, 80)
        assertEquals(Severity.STOP, tf.severity)
        assertEquals(10, tf.maxFreightMph)

        val split = advise("RAIL_VERTICAL_SPLIT_HEAD", TrackClass.CLASS_3, inches("3"))
        assertEquals(
            listOf(RemedialActionCode.I, RemedialActionCode.G),
            split.options
                .first()
                .railRemedy!!
                .codes,
        )
        assertEquals(30, split.maxFreightMph)

        val breakOut = advise("RAIL_BOLT_HOLE_CRACK", TrackClass.CLASS_3, inches("1/2"), breakOut = true)
        assertEquals(
            listOf(RemedialActionCode.A),
            breakOut.options
                .first()
                .railRemedy!!
                .codes,
        )

        val df90 = RailDefectTable.remedies(RailDefectKind.DETAIL_FRACTURE, 90)
        assertEquals(listOf("A2", "E and H"), df90.map { it.label })
        assertEquals(emptyList(), RailDefectTable.remedies(RailDefectKind.TRANSVERSE_FISSURE, 3))
    }

    @Test
    fun `speed caps never exceed the class maximum`() {
        assertEquals(10, RemedialActionCode.H.freightSpeedFor(TrackClass.CLASS_1))
        assertEquals(50, RemedialActionCode.H.freightSpeedFor(TrackClass.CLASS_5))
        assertEquals(25, RemedialActionCode.I.freightSpeedFor(TrackClass.CLASS_2))
    }

    @Test
    fun `catalog codes are unique and searchable`() {
        assertEquals(
            DefectCatalog.all.size,
            DefectCatalog.all
                .map { it.code }
                .toSet()
                .size,
        )
        assertTrue(DefectCatalog.search("gage").any { it.code == "GAGE_WIDE" })
        assertTrue(DefectCatalog.search("213.137").isNotEmpty())
        assertTrue(DefectCatalog.byGroup().keys.containsAll(DefectGroup.entries))
    }
}

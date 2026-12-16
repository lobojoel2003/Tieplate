package tieplate.core

import tieplate.core.part213.DueState
import tieplate.core.part213.Frequency
import tieplate.core.part213.InspectionSchedule
import tieplate.core.part213.SegmentSchedule
import tieplate.core.part213.TrackClass
import tieplate.core.part213.TrackType
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ScheduleTest {
    private val class3Main = SegmentSchedule(TrackClass.CLASS_3, TrackType.MAIN)

    private fun d(s: String) = LocalDate.parse(s)

    // 2026-12-13 is a Sunday; inspection weeks run Sunday to Saturday.

    @Test
    fun `frequency follows 213_233(c)`() {
        assertEquals(Frequency.WEEKLY, InspectionSchedule.frequencyFor(class3Main))
        assertEquals(Frequency.TWICE_WEEKLY, InspectionSchedule.frequencyFor(class3Main.copy(passengerOrHeavyTonnage = true)))
        assertEquals(Frequency.TWICE_WEEKLY, InspectionSchedule.frequencyFor(SegmentSchedule(TrackClass.CLASS_4, TrackType.MAIN)))
        assertEquals(Frequency.MONTHLY, InspectionSchedule.frequencyFor(SegmentSchedule(TrackClass.CLASS_1, TrackType.YARD)))
        assertEquals(Frequency.WEEKLY, InspectionSchedule.frequencyFor(SegmentSchedule(TrackClass.EXCEPTED, TrackType.SIDING)))
        assertEquals(Frequency.TWICE_WEEKLY, InspectionSchedule.frequencyFor(SegmentSchedule(TrackClass.CLASS_5, TrackType.YARD)))
    }

    @Test
    fun `weekly inspections need three full days between them`() {
        val counted = InspectionSchedule.countedDates(Frequency.WEEKLY, listOf(d("2026-12-07"), d("2026-12-10"), d("2026-12-11")))
        // Monday 7th counts; Thursday 10th is only two full days later; Friday 11th counts.
        assertEquals(listOf(d("2026-12-07"), d("2026-12-11")), counted)
    }

    @Test
    fun `inspected this week is ok`() {
        val s = InspectionSchedule.status(class3Main, listOf(d("2026-12-08"), d("2026-12-15")), d("2026-12-16"))
        assertEquals(DueState.OK, s.state)
        assertEquals("2026-12-20", s.earliestNext)
    }

    @Test
    fun `due this week becomes due soon near saturday`() {
        val history = listOf(d("2026-12-08"))
        assertEquals(DueState.DUE, InspectionSchedule.status(class3Main, history, d("2026-12-14")).state)
        assertEquals(DueState.DUE_SOON, InspectionSchedule.status(class3Main, history, d("2026-12-18")).state)
        assertEquals("2026-12-19", InspectionSchedule.status(class3Main, history, d("2026-12-18")).dueBy)
    }

    @Test
    fun `a missed week shows overdue until the next inspection`() {
        val s = InspectionSchedule.status(class3Main, listOf(d("2026-12-01")), d("2026-12-14"))
        assertEquals(DueState.OVERDUE, s.state)
        assertEquals(listOf("2026-12-06"), s.missedPeriods)
    }

    @Test
    fun `twice weekly needs two inspections a day apart`() {
        val heavy = class3Main.copy(passengerOrHeavyTonnage = true)
        val one = InspectionSchedule.status(heavy, listOf(d("2026-12-14")), d("2026-12-15"))
        assertEquals(DueState.DUE, one.state)
        assertEquals("2026-12-16", one.earliestNext)
        // Two left with Friday as the latest start: impossible from Saturday.
        val late = InspectionSchedule.status(heavy, listOf(d("2026-12-08")), d("2026-12-19"))
        assertEquals(DueState.OVERDUE, late.state)
        val done = InspectionSchedule.status(heavy, listOf(d("2026-12-14"), d("2026-12-16")), d("2026-12-17"))
        assertEquals(DueState.OK, done.state)
    }

    @Test
    fun `monthly track needs twenty days between inspections`() {
        val yard = SegmentSchedule(TrackClass.CLASS_1, TrackType.YARD)
        val s = InspectionSchedule.status(yard, listOf(d("2026-11-25")), d("2026-12-10"))
        assertEquals(DueState.DUE, s.state)
        assertEquals("2026-12-16", s.earliestNext)
    }

    @Test
    fun `rarely used track is inspected before use`() {
        val spur = class3Main.copy(usedLessThanWeekly = true)
        assertEquals(DueState.BEFORE_USE, InspectionSchedule.status(spur, listOf(d("2026-12-01")), d("2026-12-16")).state)
    }

    @Test
    fun `no history means never inspected`() {
        assertEquals(DueState.NEVER, InspectionSchedule.status(class3Main, emptyList(), d("2026-12-16")).state)
    }

    @Test
    fun `the week of the first inspection is not judged`() {
        val heavy = class3Main.copy(passengerOrHeavyTonnage = true)
        // First record ever on Friday the 11th (one inspection that week), then two this week.
        val s = InspectionSchedule.status(heavy, listOf(d("2026-12-11"), d("2026-12-14"), d("2026-12-16")), d("2026-12-17"))
        assertEquals(emptyList(), s.missedPeriods)
    }
}

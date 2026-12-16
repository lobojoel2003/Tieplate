package tieplate.core.part213

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Inspection frequencies from 213.233(c) and 213.235. */
@Serializable
public enum class Frequency(
    public val label: String,
    public val period: Period,
    public val requiredPerPeriod: Int,
    /** The "at least N calendar days interval between inspections" from 213.233(c); 0 when none. */
    public val intervalDays: Int,
) {
    WEEKLY("Weekly, at least 3 calendar days apart", Period.WEEK, 1, 3),
    TWICE_WEEKLY("Twice weekly, at least 1 calendar day apart", Period.WEEK, 2, 1),
    MONTHLY("Monthly, at least 20 calendar days apart", Period.MONTH, 1, 20),
    SWITCHES_MONTHLY("Monthly on foot (213.235)", Period.MONTH, 1, 0),
    ;

    @Serializable
    public enum class Period { WEEK, MONTH }
}

/** The scheduling facts about a track segment. */
@Serializable
public data class SegmentSchedule(
    val trackClass: TrackClass,
    val trackType: TrackType,
    /** Carries passenger trains, or more than 10 million gross tons in the preceding calendar year. */
    val passengerOrHeavyTonnage: Boolean = false,
    /** Used less than once a week: inspect before use instead of weekly (213.233(c)). */
    val usedLessThanWeekly: Boolean = false,
)

/** How a segment stands against its inspection schedule today. */
@Serializable
public enum class DueState(
    public val label: String,
) {
    OK("Inspected"),
    DUE("Due"),
    DUE_SOON("Due soon"),
    OVERDUE("Overdue"),
    BEFORE_USE("Inspect before use"),
    NEVER("Never inspected"),
}

@Serializable
public data class ScheduleStatus(
    val frequency: Frequency,
    val state: DueState,
    val periodStart: String,
    val periodEnd: String,
    val requiredInPeriod: Int,
    val doneInPeriod: Int,
    /** Latest date to start the next required inspection and still comply this period. */
    val dueBy: String?,
    /** Earliest date the next inspection counts, given the minimum interval. */
    val earliestNext: String?,
    val lastInspected: String?,
    /** Earlier periods (newest first, within the lookback) that did not get the required inspections. */
    val missedPeriods: List<String>,
    val note: String,
)

/**
 * 213.233(c) track inspection schedule.
 *
 * An inspection week runs Sunday through Saturday (213.233(c) note 1); a month is
 * a calendar month. "At least N calendar days interval between inspections" is
 * read conservatively as N full calendar days between the two inspection dates,
 * so after a Monday inspection a weekly segment next counts on Friday. Several
 * inspections on one day count once.
 */
public object InspectionSchedule {
    public fun frequencyFor(s: SegmentSchedule): Frequency =
        when {
            s.trackClass == TrackClass.CLASS_4 || s.trackClass == TrackClass.CLASS_5 -> Frequency.TWICE_WEEKLY

            // Excepted track is inspected at the Class 1 frequency (213.4(c)).
            s.trackType.isMainOrSiding -> if (s.passengerOrHeavyTonnage) Frequency.TWICE_WEEKLY else Frequency.WEEKLY

            else -> Frequency.MONTHLY
        }

    public fun periodStart(
        f: Frequency,
        date: LocalDate,
    ): LocalDate =
        when (f.period) {
            Frequency.Period.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            Frequency.Period.MONTH -> date.withDayOfMonth(1)
        }

    public fun periodEnd(
        f: Frequency,
        date: LocalDate,
    ): LocalDate =
        when (f.period) {
            Frequency.Period.WEEK -> periodStart(f, date).plusDays(6)
            Frequency.Period.MONTH -> date.with(TemporalAdjusters.lastDayOfMonth())
        }

    /** Smallest gap in days between two inspection dates that both count. */
    public fun minGapDays(f: Frequency): Long = if (f.intervalDays == 0) 1 else f.intervalDays + 1L

    /**
     * Dates that count toward the schedule: distinct, in order, each at least
     * [minGapDays] after the previous counted date.
     */
    public fun countedDates(
        f: Frequency,
        dates: Collection<LocalDate>,
    ): List<LocalDate> {
        val gap = minGapDays(f)
        val out = ArrayList<LocalDate>()
        for (d in dates.toSortedSet()) {
            val last = out.lastOrNull()
            if (last == null || ChronoUnit.DAYS.between(last, d) >= gap) out += d
        }
        return out
    }

    public fun status(
        segment: SegmentSchedule,
        inspectionDates: Collection<LocalDate>,
        today: LocalDate,
        frequency: Frequency = frequencyFor(segment),
        lookbackPeriods: Int = 8,
    ): ScheduleStatus {
        val f = frequency
        val past = inspectionDates.filter { !it.isAfter(today) }
        val counted = countedDates(f, past)
        val start = periodStart(f, today)
        val end = periodEnd(f, today)
        val done = counted.count { !it.isBefore(start) && !it.isAfter(end) }
        val last = counted.lastOrNull()
        val gap = minGapDays(f)
        val earliest = last?.plusDays(gap)?.let { if (it.isBefore(today)) today else it } ?: today

        val missed = missedPeriods(f, counted, start, lookbackPeriods)

        if (segment.usedLessThanWeekly && f == Frequency.WEEKLY && done == 0) {
            return ScheduleStatus(
                f,
                DueState.BEFORE_USE,
                start.toString(),
                end.toString(),
                f.requiredPerPeriod,
                done,
                dueBy = null,
                earliestNext = earliest.toString(),
                lastInspected = last?.toString(),
                missedPeriods = emptyList(),
                note = "Used less than once a week: inspect before the next use (213.233(c)).",
            )
        }

        if (last == null) {
            return ScheduleStatus(
                f,
                DueState.NEVER,
                start.toString(),
                end.toString(),
                f.requiredPerPeriod,
                0,
                dueBy = end.minusDays((f.requiredPerPeriod - 1) * gap).toString(),
                earliestNext = today.toString(),
                lastInspected = null,
                missedPeriods = emptyList(),
                note = "No inspection on record.",
            )
        }

        if (done >= f.requiredPerPeriod) {
            val nextStart = end.plusDays(1)
            val next = maxOf(nextStart, last.plusDays(gap))
            return ScheduleStatus(
                f,
                DueState.OK,
                start.toString(),
                end.toString(),
                f.requiredPerPeriod,
                done,
                dueBy = null,
                earliestNext = next.toString(),
                lastInspected = last.toString(),
                missedPeriods = missed,
                note = "Inspections complete for this ${periodWord(f)}. Next counts from $next.",
            )
        }

        val remaining = f.requiredPerPeriod - done
        val latestStart = end.minusDays((remaining - 1) * gap)
        val feasible = !earliest.isAfter(latestStart)
        val previousMissed = missed.firstOrNull() == previousPeriodStart(f, start).toString()
        val daysLeft = ChronoUnit.DAYS.between(today, latestStart)
        val state =
            when {
                !feasible -> DueState.OVERDUE
                previousMissed && done == 0 -> DueState.OVERDUE
                daysLeft <= 1 -> DueState.DUE_SOON
                else -> DueState.DUE
            }
        val note =
            when {
                !feasible -> "Cannot fit $remaining more inspection(s) before $end with the required interval."
                previousMissed && done == 0 -> "The previous ${periodWord(f)} missed its required inspection."
                else -> "$remaining more by $end; next counts from $earliest."
            }
        return ScheduleStatus(
            f,
            state,
            start.toString(),
            end.toString(),
            f.requiredPerPeriod,
            done,
            dueBy = latestStart.toString(),
            earliestNext = earliest.toString(),
            lastInspected = last.toString(),
            missedPeriods = missed,
            note = note,
        )
    }

    private fun periodWord(f: Frequency) = if (f.period == Frequency.Period.WEEK) "week" else "month"

    private fun previousPeriodStart(
        f: Frequency,
        start: LocalDate,
    ): LocalDate =
        when (f.period) {
            Frequency.Period.WEEK -> start.minusWeeks(1)
            Frequency.Period.MONTH -> start.minusMonths(1)
        }

    /** Completed periods before [currentStart] (newest first) that lack the required count, after the first inspection. */
    private fun missedPeriods(
        f: Frequency,
        counted: List<LocalDate>,
        currentStart: LocalDate,
        lookback: Int,
    ): List<String> {
        val first = counted.firstOrNull() ?: return emptyList()
        val out = ArrayList<String>()
        var pStart = previousPeriodStart(f, currentStart)
        repeat(lookback) {
            val pEnd = periodEnd(f, pStart)
            if (pEnd.isBefore(first)) return out
            val n = counted.count { !it.isBefore(pStart) && !it.isAfter(pEnd) }
            // The period holding the first inspection on record is not judged: records began mid-period.
            if (n < f.requiredPerPeriod && pStart.isAfter(periodStart(f, first))) out += pStart.toString()
            pStart = previousPeriodStart(f, pStart)
        }
        return out
    }
}

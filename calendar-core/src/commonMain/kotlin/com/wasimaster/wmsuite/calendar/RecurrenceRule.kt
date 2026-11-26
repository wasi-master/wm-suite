package com.wasimaster.wmsuite.calendar

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.time.Instant

/** RFC 5545 FREQ, finest first. */
enum class Freq { SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, MONTHLY, YEARLY }

/**
 * One BYDAY entry: a weekday, and for MONTHLY and YEARLY rules which one of
 * the period ([ordinal] 2 is the second, -1 the last, 0 every one).
 */
data class WeekdayNum(val ordinal: Int, val day: DayOfWeek) {
    init {
        require(ordinal in -53..53) { "BYDAY ordinal out of range: $ordinal" }
    }
}

/** Where a rule stops, in the form its UNTIL was written in. */
sealed interface Until {
    /** A date; occurrences on that day still count. */
    data class OnDate(val date: LocalDate) : Until

    /** A wall time with no zone, for a floating event. */
    data class Floating(val dateTime: LocalDateTime) : Until

    /** An instant, the form RFC 5545 asks for when DTSTART has a zone. */
    data class AtInstant(val instant: Instant) : Until
}

/**
 * The whole of RFC 5545's RRULE, plus RFC 7529's RSCALE and SKIP carried
 * through untouched. Lists are kept in the order they were written.
 *
 * [extras] holds parts this model does not know, in order, so a rule read
 * from a server and written back loses nothing.
 */
data class RecurrenceRule(
    val freq: Freq,
    val interval: Int = 1,
    val count: Int? = null,
    val until: Until? = null,
    val bySecond: List<Int> = emptyList(),
    val byMinute: List<Int> = emptyList(),
    val byHour: List<Int> = emptyList(),
    val byDay: List<WeekdayNum> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byYearDay: List<Int> = emptyList(),
    val byWeekNo: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val bySetPos: List<Int> = emptyList(),
    /** Null when the rule did not say; Monday is then in force. */
    val wkst: DayOfWeek? = null,
    val rscale: String? = null,
    val skip: String? = null,
    val extras: List<Pair<String, String>> = emptyList(),
) {
    init {
        require(interval >= 1) { "INTERVAL must be at least 1" }
        require(count == null || count >= 1) { "COUNT must be at least 1" }
        require(count == null || until == null) { "COUNT and UNTIL cannot both be set" }
        require(bySecond.all { it in 0..60 }) { "BYSECOND out of range" }
        require(byMinute.all { it in 0..59 }) { "BYMINUTE out of range" }
        require(byHour.all { it in 0..23 }) { "BYHOUR out of range" }
        require(byMonthDay.all { it != 0 && it in -31..31 }) { "BYMONTHDAY out of range" }
        require(byYearDay.all { it != 0 && it in -366..366 }) { "BYYEARDAY out of range" }
        require(byWeekNo.all { it != 0 && it in -53..53 }) { "BYWEEKNO out of range" }
        require(byMonth.all { it in 1..12 }) { "BYMONTH out of range" }
        require(bySetPos.all { it != 0 && it in -366..366 }) { "BYSETPOS out of range" }
    }

    val weekStart: DayOfWeek get() = wkst ?: DayOfWeek.MONDAY

    /** Whether the series ends on its own. */
    val isFinite: Boolean get() = count != null || until != null

    /** The rule with its end replaced: none, a count, or a last moment. */
    fun withEnd(count: Int? = null, until: Until? = null): RecurrenceRule = copy(count = count, until = until)

    /** Whether the rule uses parts RFC 7529 adds, which only some servers understand. */
    val usesRscale: Boolean get() = rscale != null || skip != null

    override fun toString(): String = RRuleCodec.format(this)
}

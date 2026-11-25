package com.wasimaster.wmsuite.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Turns one RRULE into the wall times it names, in order.
 *
 * Works in the wall time of DTSTART, as RFC 5545 asks: a daily 09:00 stays at
 * 09:00 across a clock change. [zone] is needed only to compare against an
 * UNTIL written as an instant; null means a floating event, where such an
 * UNTIL is read as UTC wall time.
 *
 * DTSTART is always the first occurrence and counts toward COUNT, matching
 * what Google, Apple and Outlook show for a start that does not fit its rule.
 * There is no year limit: unlike Android's provider, nothing here stops at 2037.
 */
object RecurrenceExpander {

    /** Periods in a row that may produce nothing before the rule is taken to be empty for good. */
    private const val MAX_EMPTY_PERIODS = 50_000

    /**
     * The Gregorian calendar repeats every 400 years (146,097 days, exactly 20,871 weeks), so
     * once a whole cycle of periods came up empty every later one will too. Without this an
     * impossible YEARLY rule walked 50,000 years, a day at a time, on every redraw.
     */
    private fun emptyLimit(freq: Freq): Int = when (freq) {
        Freq.YEARLY -> 400
        Freq.MONTHLY -> 400 * 12
        Freq.WEEKLY -> 146_097 / 7
        else -> MAX_EMPTY_PERIODS
    }

    /**
     * Every occurrence of [rule] starting at [start], from [from] on when given. A rule
     * with no end gives an endless sequence; take what you need.
     *
     * RFC 5545 times have whole seconds, so a fraction of a second on [start] is dropped:
     * otherwise DTSTART alone kept it and never equalled its RECURRENCE-ID or EXDATE.
     */
    fun expand(rule: RecurrenceRule, start: LocalDateTime, zone: ZoneId? = null, from: LocalDateTime? = null): Sequence<LocalDateTime> =
        expand(rule, start, zone, from, startAlways = true)

    /**
     * With [startAlways] false, [start] is only there when the rule names it, as for an EXRULE:
     * RFC 2445 excludes DTSTART only when the EXRULE itself matches it.
     */
    internal fun expand(rule: RecurrenceRule, start: LocalDateTime, zone: ZoneId?, from: LocalDateTime?, startAlways: Boolean): Sequence<LocalDateTime> {
        val start = start.truncatedTo(ChronoUnit.SECONDS)
        val seq = sequence {
            val r = Normalized(rule, start)
            val beyond = untilTest(rule.until, zone)
            var emitted = 0
            if (startAlways) {
                yield(start)
                emitted++
                if (rule.count != null && emitted >= rule.count) return@sequence
            }
            // A COUNT rule counts every occurrence before [from] too, so it may skip ahead only
            // where each period holds the same number: then the skipped ones are counted, not walked.
            val ahead = if (rule.count != null && from != null) r.countedSkip(from, startAlways) else null
            if (ahead != null) {
                val before = emitted + ahead.second
                if (before >= rule.count!!) return@sequence
                emitted = before.toInt()
            }
            val periods = (if (ahead != null) r.periodsFrom(ahead.first, null) else r.periods(if (rule.count == null) from else null)).iterator()
            val limit = emptyLimit(rule.freq)
            var empty = 0
            while (true) {
                // A big INTERVAL runs off the end of what java.time can hold; the rule ends there.
                val period = try {
                    if (!periods.hasNext()) break
                    periods.next()
                } catch (e: DateTimeException) {
                    return@sequence
                } catch (e: ArithmeticException) {
                    return@sequence
                }
                if (period.after != null && beyond(period.after)) return@sequence
                val list = period.candidates
                if (list.isEmpty()) {
                    if (++empty > limit) return@sequence
                    continue
                }
                empty = 0
                for (c in list) {
                    if (c < start || (c == start && startAlways)) continue
                    if (beyond(c)) return@sequence
                    yield(c)
                    emitted++
                    if (rule.count != null && emitted >= rule.count) return@sequence
                }
            }
        }
        return if (from == null) seq else seq.dropWhile { it < from }
    }

    private fun untilTest(until: Until?, zone: ZoneId?): (LocalDateTime) -> Boolean = when (until) {
        null -> { _ -> false }
        is Until.OnDate -> { t -> t.toLocalDate() > until.date }
        is Until.Floating -> { t -> t > until.dateTime }
        is Until.AtInstant -> if (zone == null) {
            val wall = LocalDateTime.ofInstant(until.instant, ZoneOffset.UTC)
            ({ t -> t > wall })
        } else {
            ({ t -> ZonedDateTime.of(t, zone).toInstant() > until.instant })
        }
    }

    /** One period's occurrences, sorted, and a moment no earlier than the period's start. */
    private class Period(val candidates: List<LocalDateTime>, val after: LocalDateTime?)

    /** The rule with RFC 5545's defaults filled in from DTSTART, as dateutil and lib-recur do. */
    private class Normalized(rule: RecurrenceRule, val start: LocalDateTime) {
        val freq = rule.freq
        val interval = rule.interval
        val wkst: DayOfWeek = rule.weekStart
        val byMonth: List<Int>
        val byMonthDay: List<Int>
        val byDay: List<WeekdayNum>
        val byYearDay = rule.byYearDay
        val byWeekNo = if (rule.freq == Freq.YEARLY) rule.byWeekNo else emptyList()
        val bySetPos = rule.bySetPos
        val byHour: List<Int>
        val byMinute: List<Int>
        val bySecond: List<Int>

        init {
            // BYWEEKNO is ignored outside YEARLY, so it must not turn the start-day defaults off either.
            val noDayParts = byWeekNo.isEmpty() && rule.byYearDay.isEmpty() && rule.byMonthDay.isEmpty() && rule.byDay.isEmpty()
            var month = rule.byMonth
            var monthDay = rule.byMonthDay
            var day = rule.byDay
            if (noDayParts) {
                when (rule.freq) {
                    Freq.YEARLY -> {
                        if (month.isEmpty()) month = listOf(start.monthValue)
                        monthDay = listOf(start.dayOfMonth)
                    }
                    Freq.MONTHLY -> monthDay = listOf(start.dayOfMonth)
                    Freq.WEEKLY -> day = listOf(WeekdayNum(0, start.dayOfWeek))
                    else -> Unit
                }
            }
            byMonth = month
            byMonthDay = monthDay
            byDay = day
            byHour = rule.byHour.ifEmpty { if (rule.freq > Freq.HOURLY) listOf(start.hour) else emptyList() }
            byMinute = rule.byMinute.ifEmpty { if (rule.freq > Freq.MINUTELY) listOf(start.minute) else emptyList() }
            bySecond = rule.bySecond.ifEmpty { if (rule.freq > Freq.SECONDLY) listOf(start.second) else emptyList() }.map { it.coerceAtMost(59) }
        }

        private val times: List<LocalTime> by lazy {
            byHour.distinct().flatMap { h -> byMinute.distinct().flatMap { m -> bySecond.distinct().map { s -> LocalTime.of(h, m, s) } } }.sorted()
        }

        fun periods(from: LocalDateTime?): Sequence<Period> = periodsFrom(skip(from), from)

        /** Periods from index [k0] on; the sub-daily ones start from [from] instead. */
        fun periodsFrom(k0: Int, from: LocalDateTime?): Sequence<Period> = when (freq) {
            Freq.YEARLY -> generateSequence(k0) { it + 1 }.map { k -> yearPeriod(Math.addExact(start.year, Math.multiplyExact(k, interval))) }
            Freq.MONTHLY -> generateSequence(k0) { it + 1 }.map { k ->
                val ym = YearMonth.from(start).plusMonths(k.toLong() * interval)
                datePeriod(daysOf(ym.atDay(1), ym.lengthOfMonth()))
            }
            Freq.WEEKLY -> {
                val first = start.toLocalDate().with(TemporalAdjusters.previousOrSame(wkst))
                generateSequence(k0) { it + 1 }.map { k -> datePeriod(daysOf(first.plusWeeks(k.toLong() * interval), 7)) }
            }
            Freq.DAILY -> generateSequence(k0) { it + 1 }.map { k -> datePeriod(listOf(start.toLocalDate().plusDays(k.toLong() * interval))) }
            Freq.HOURLY, Freq.MINUTELY, Freq.SECONDLY -> subDaily(from)
        }

        /** The first period index worth looking at for [from], when nothing has to be counted up to it. */
        private fun skip(from: LocalDateTime?): Int {
            if (from == null || from <= start) return 0
            val units = when (freq) {
                Freq.YEARLY -> (from.year - start.year).toLong() - 1
                Freq.MONTHLY -> ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(from)) - 1
                Freq.WEEKLY -> ChronoUnit.WEEKS.between(start.toLocalDate(), from.toLocalDate()) - 1
                Freq.DAILY -> ChronoUnit.DAYS.between(start.toLocalDate(), from.toLocalDate()) - 1
                else -> 0
            }
            return (units / interval).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        }

        /**
         * For a COUNT rule: the period index to go on from for [from], and how many occurrences the
         * periods before it hold, or null when that cannot be known without walking them. Period 0
         * is counted as the walk would, since it may hold times before DTSTART; every later one holds
         * [perPeriod].
         */
        fun countedSkip(from: LocalDateTime, startAlways: Boolean): Pair<Int, Long>? {
            val k = skip(from)
            if (k < 2) return null
            val each = perPeriod() ?: return null
            val first = periodsFrom(0, null).first().candidates.count { it > start || (it == start && !startAlways) }
            return k to first + (k - 1).toLong() * each
        }

        /**
         * How many occurrences every period holds when that is the same for all of them: a plain
         * DAILY or WEEKLY, a day of the month every month has, an nth weekday (1st to 4th, or last
         * to 4th from last) of each month. Null for anything else, such as the 31st or a 5th Monday.
         */
        private fun perPeriod(): Int? {
            if (byYearDay.isNotEmpty() || byWeekNo.isNotEmpty() || times.isEmpty()) return null
            val days = when (freq) {
                Freq.DAILY -> if (byMonth.isEmpty() && byMonthDay.isEmpty() && byDay.isEmpty()) 1 else return null
                Freq.WEEKLY -> if (byMonth.isEmpty() && byMonthDay.isEmpty()) byDay.map { it.day }.distinct().size.takeIf { it > 0 } ?: 7 else return null
                Freq.MONTHLY -> if (byMonth.isEmpty()) daysEachMonth(28) ?: return null else return null
                Freq.YEARLY -> {
                    val months = byMonth.distinct()
                    if (months.isEmpty() || months.any { it !in 1..12 }) return null
                    val shortest = months.minOf { if (it == 2) 28 else if (it in setOf(4, 6, 9, 11)) 30 else 31 }
                    months.size * (daysEachMonth(shortest) ?: return null)
                }
                else -> return null
            }
            val n = days * times.size
            if (bySetPos.isEmpty()) return n
            return bySetPos.map { if (it > 0) it - 1 else n + it }.filter { it in 0 until n }.distinct().size
        }

        /** Days a month of at least [shortest] days always holds, or null when that varies. */
        private fun daysEachMonth(shortest: Int): Int? = when {
            byMonthDay.isNotEmpty() && byDay.isEmpty() ->
                // One sign only: the 1st and the 28th from last are one day in a 28-day February.
                byMonthDay.distinct().takeIf { d -> d.all { it in 1..shortest } || d.all { it in -shortest..-1 } }?.size
            byDay.isNotEmpty() && byMonthDay.isEmpty() ->
                byDay.distinct().takeIf { d -> d.all { it.ordinal in 1..4 } || d.all { it.ordinal in -4..-1 } }?.size
            else -> null
        }

        private fun daysOf(first: LocalDate, n: Int): List<LocalDate> = List(n) { first.plusDays(it.toLong()) }

        private fun yearPeriod(year: Int): Period {
            val days: List<LocalDate> = when {
                byWeekNo.isNotEmpty() -> weekNoDays(year)
                byMonth.isNotEmpty() && byYearDay.isEmpty() -> byMonth.distinct().sorted().flatMap { m ->
                    val ym = YearMonth.of(year, m)
                    daysOf(ym.atDay(1), ym.lengthOfMonth())
                }
                else -> {
                    val first = LocalDate.of(year, 1, 1)
                    daysOf(first, first.lengthOfYear())
                }
            }
            return datePeriod(days)
        }

        /** The days of the listed weeks of week-year [year], which may spill into the years either side. */
        private fun weekNoDays(year: Int): List<LocalDate> {
            val week1 = week1Start(year)
            val weeks = (ChronoUnit.DAYS.between(week1, week1Start(year + 1)) / 7).toInt()
            return byWeekNo.map { if (it < 0) weeks + it + 1 else it }.filter { it in 1..weeks }.distinct().sorted()
                .flatMap { w -> daysOf(week1.plusWeeks((w - 1).toLong()), 7) }
        }

        private fun week1Start(year: Int): LocalDate = LocalDate.of(year, 1, 4).with(TemporalAdjusters.previousOrSame(wkst))

        private fun datePeriod(days: List<LocalDate>): Period {
            val matching = days.filter { dayMatches(it) }
            val list = matching.flatMap { d -> times.map { d.atTime(it) } }
            return Period(setPos(list), days.firstOrNull()?.atStartOfDay())
        }

        private fun setPos(list: List<LocalDateTime>): List<LocalDateTime> {
            if (bySetPos.isEmpty() || list.isEmpty()) return list
            return bySetPos.mapNotNull { p ->
                val i = if (p > 0) p - 1 else list.size + p
                list.getOrNull(i)
            }.distinct().sorted()
        }

        fun dayMatches(d: LocalDate): Boolean {
            if (byMonth.isNotEmpty() && d.monthValue !in byMonth) return false
            if (byYearDay.isNotEmpty()) {
                val doy = d.dayOfYear
                val back = doy - d.lengthOfYear() - 1
                if (doy !in byYearDay && back !in byYearDay) return false
            }
            if (byMonthDay.isNotEmpty()) {
                val dom = d.dayOfMonth
                val back = dom - d.lengthOfMonth() - 1
                if (dom !in byMonthDay && back !in byMonthDay) return false
            }
            if (byDay.isNotEmpty() && byDay.none { weekdayMatches(it, d) }) return false
            return true
        }

        private fun weekdayMatches(w: WeekdayNum, d: LocalDate): Boolean {
            if (w.day != d.dayOfWeek) return false
            if (w.ordinal == 0) return true
            return when {
                freq == Freq.MONTHLY || (freq == Freq.YEARLY && byMonth.isNotEmpty()) -> {
                    val forward = (d.dayOfMonth - 1) / 7 + 1
                    val backward = -((d.lengthOfMonth() - d.dayOfMonth) / 7 + 1)
                    w.ordinal == forward || w.ordinal == backward
                }
                freq == Freq.YEARLY && byWeekNo.isEmpty() -> {
                    val forward = (d.dayOfYear - 1) / 7 + 1
                    val backward = -((d.lengthOfYear() - d.dayOfYear) / 7 + 1)
                    w.ordinal == forward || w.ordinal == backward
                }
                // An ordinal means nothing for the other frequencies; read it as the plain weekday.
                else -> true
            }
        }

        /** HOURLY, MINUTELY and SECONDLY: one period per step, skipping whole days and hours that cannot match. */
        private fun subDaily(from: LocalDateTime?): Sequence<Period> = sequence {
            val unit = when (freq) {
                Freq.HOURLY -> ChronoUnit.HOURS
                Freq.MINUTELY -> ChronoUnit.MINUTES
                else -> ChronoUnit.SECONDS
            }
            val origin = start.truncatedTo(unit)
            var n = 0L
            if (from != null && from > start) n = (unit.between(origin, from) / interval - 1).coerceAtLeast(0)
            while (true) {
                val cursor = origin.plus(n * interval, unit)
                val day = cursor.toLocalDate()
                if (!dayMatches(day)) {
                    yield(Period(emptyList(), cursor))
                    n = jumpTo(origin, unit, day.plusDays(1).atStartOfDay(), n)
                    continue
                }
                if (byHourLimits() && cursor.hour !in byHour) {
                    yield(Period(emptyList(), cursor))
                    n = jumpTo(origin, unit, cursor.truncatedTo(ChronoUnit.HOURS).plusHours(1), n)
                    continue
                }
                val list = when (freq) {
                    Freq.HOURLY -> byMinute.distinct().flatMap { m -> bySecond.distinct().map { s -> cursor.withMinute(m).withSecond(s) } }.sorted()
                    Freq.MINUTELY -> if (byMinute.isNotEmpty() && cursor.minute !in byMinute) emptyList()
                    else bySecond.distinct().sorted().map { s -> cursor.withSecond(s) }
                    else -> if ((byMinute.isNotEmpty() && cursor.minute !in byMinute) || (bySecond.isNotEmpty() && cursor.second !in bySecond)) emptyList()
                    else listOf(cursor)
                }
                yield(Period(setPos(list), cursor))
                n++
            }
        }

        private fun byHourLimits() = byHour.isNotEmpty()

        /** The step index of the first step at or after [target], never going backwards. */
        private fun jumpTo(origin: LocalDateTime, unit: ChronoUnit, target: LocalDateTime, current: Long): Long {
            val units = unit.between(origin, target)
            val steps = (units + interval - 1) / interval
            return maxOf(current + 1, steps)
        }
    }
}

/**
 * A whole RFC 5545 recurrence set: DTSTART, any number of RRULEs, RDATEs, EXDATEs and the old
 * EXRULE, as wall times in DTSTART's zone. Callers turn EXDATEs and RDATEs written in another
 * zone into that wall time before building one.
 */
data class RecurrenceSet(
    val start: LocalDateTime,
    val zone: ZoneId? = null,
    val rules: List<RecurrenceRule> = emptyList(),
    val rdates: List<LocalDateTime> = emptyList(),
    val exdates: Set<LocalDateTime> = emptySet(),
    val exrules: List<RecurrenceRule> = emptyList(),
) {
    /** Whether there is more than the single DTSTART. */
    val repeats: Boolean get() = rules.isNotEmpty() || rdates.isNotEmpty()

    /** Every occurrence in order, without duplicates and without the excluded ones, from [from] on. */
    fun occurrences(from: LocalDateTime? = null): Sequence<LocalDateTime> {
        // Whole seconds throughout, as RecurrenceExpander gives, so equal times compare equal.
        val start = start.truncatedTo(ChronoUnit.SECONDS)
        val sources = buildList {
            if (rules.isEmpty()) add(sequenceOf(start)) else rules.forEach { add(RecurrenceExpander.expand(it, start, zone, from)) }
            if (rdates.isNotEmpty()) add(rdates.map { it.truncatedTo(ChronoUnit.SECONDS) }.sorted().asSequence())
        }
        var merged = mergeSorted(sources)
        if (from != null) merged = merged.dropWhile { it < from }
        if (exdates.isNotEmpty()) {
            val excluded = exdates.mapTo(HashSet()) { it.truncatedTo(ChronoUnit.SECONDS) }
            merged = merged.filter { it !in excluded }
        }
        if (exrules.isNotEmpty()) {
            // Not the plain expansion, which always gives DTSTART and so always excluded it.
            val excluded = mergeSorted(exrules.map { RecurrenceExpander.expand(it, start, zone, from, startAlways = false) }).iterator()
            var next: LocalDateTime? = if (excluded.hasNext()) excluded.next() else null
            merged = merged.filter { t ->
                while (next != null && next!! < t) next = if (excluded.hasNext()) excluded.next() else null
                next != t
            }
        }
        return merged
    }

    /** Occurrences starting in [from, until). */
    fun between(from: LocalDateTime, until: LocalDateTime): List<LocalDateTime> =
        occurrences(from).takeWhile { it < until }.toList()

    /** How many occurrences there are at most, or null for an endless set. Counts up to [cap]. */
    fun count(cap: Int = 100_000): Int? {
        if (rules.any { !it.isFinite }) return null
        return occurrences().take(cap + 1).count().takeIf { it <= cap }
    }

    companion object {
        /** Merges ascending sequences into one ascending sequence, dropping equal neighbours. */
        fun mergeSorted(sources: List<Sequence<LocalDateTime>>): Sequence<LocalDateTime> = sequence {
            val its = sources.map { it.iterator() }
            val heads = arrayOfNulls<LocalDateTime>(its.size)
            for (i in its.indices) if (its[i].hasNext()) heads[i] = its[i].next()
            var last: LocalDateTime? = null
            while (true) {
                var min = -1
                for (i in heads.indices) {
                    val h = heads[i] ?: continue
                    if (min < 0 || h < heads[min]!!) min = i
                }
                if (min < 0) break
                val v = heads[min]!!
                heads[min] = if (its[min].hasNext()) its[min].next() else null
                if (v != last) {
                    yield(v)
                    last = v
                }
            }
        }
    }
}

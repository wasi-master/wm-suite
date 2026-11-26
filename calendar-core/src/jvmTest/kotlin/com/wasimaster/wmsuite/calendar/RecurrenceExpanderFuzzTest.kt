package com.wasimaster.wmsuite.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Random
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.toJavaDayOfWeek
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toKotlinDayOfWeek
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.datetime.toKotlinTimeZone
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/**
 * Random rules checked against a slow, day-by-day reading of RFC 5545 written independently of
 * [RecurrenceExpander], plus malformed and extreme rules that must neither throw nor hang.
 */
class RecurrenceExpanderFuzzTest {

    private val zones = listOf(null, "America/New_York", "Europe/London", "Asia/Dhaka", "Australia/Lord_Howe", "Pacific/Apia", "UTC")
        .map { it?.let(ZoneId::of) }

    // The reference below is written in java.time, independently of the kotlinx code under test;
    // these carry values across.
    private fun LocalDateTime.k() = toKotlinLocalDateTime()
    private fun kotlinx.datetime.LocalDateTime.j() = toJavaLocalDateTime()

    private fun expand(rule: RecurrenceRule, start: LocalDateTime, zone: ZoneId? = null, from: LocalDateTime? = null): Sequence<LocalDateTime> =
        RecurrenceExpander.expand(rule, start.k(), zone?.toKotlinTimeZone(), from?.k()).map { it.j() }

    // ---- reference ----

    private fun sameWeekdays(days: List<LocalDate>, d: LocalDate) = days.filter { it.dayOfWeek == d.dayOfWeek }

    private fun ordinalMatches(ord: Int, d: LocalDate, scope: List<LocalDate>): Boolean {
        val same = sameWeekdays(scope, d)
        val i = same.indexOf(d)
        return ord == i + 1 || ord == i - same.size
    }

    private fun monthDays(d: LocalDate): List<LocalDate> = (1..d.lengthOfMonth()).map { d.withDayOfMonth(it) }
    private fun yearDays(d: LocalDate): List<LocalDate> = (1..d.lengthOfYear()).map { d.withDayOfYear(it) }

    /** Every occurrence on or before [last], by brute force over days. Only DAILY to YEARLY, no BYHOUR and finer, no BYWEEKNO. */
    private fun reference(rule: RecurrenceRule, start: LocalDateTime, zone: ZoneId?, last: LocalDate): List<LocalDateTime> {
        val noDays = rule.byDay.isEmpty() && rule.byMonthDay.isEmpty() && rule.byYearDay.isEmpty()
        val byMonth = if (noDays && rule.freq == Freq.YEARLY && rule.byMonth.isEmpty()) listOf(start.monthValue) else rule.byMonth
        val byMonthDay = if (noDays && (rule.freq == Freq.YEARLY || rule.freq == Freq.MONTHLY)) listOf(start.dayOfMonth) else rule.byMonthDay
        val byDay = if (noDays && rule.freq == Freq.WEEKLY) listOf(WeekdayNum(0, start.dayOfWeek.toKotlinDayOfWeek())) else rule.byDay
        val wk = rule.weekStart.toJavaDayOfWeek()
        val s = start.toLocalDate()
        fun weekOf(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(wk))
        fun key(d: LocalDate): Long = when (rule.freq) {
            Freq.DAILY -> ChronoUnit.DAYS.between(s, d)
            Freq.WEEKLY -> ChronoUnit.WEEKS.between(weekOf(s), weekOf(d))
            Freq.MONTHLY -> ChronoUnit.MONTHS.between(YearMonth.from(s), YearMonth.from(d))
            else -> (d.year - s.year).toLong()
        }
        fun matches(d: LocalDate): Boolean {
            if (byMonth.isNotEmpty() && d.monthValue !in byMonth) return false
            if (rule.byYearDay.isNotEmpty() && rule.byYearDay.none { it == d.dayOfYear || it == d.dayOfYear - d.lengthOfYear() - 1 }) return false
            if (byMonthDay.isNotEmpty() && byMonthDay.none { it == d.dayOfMonth || it == d.dayOfMonth - d.lengthOfMonth() - 1 }) return false
            if (byDay.isNotEmpty() && byDay.none { w ->
                    w.day == d.dayOfWeek.toKotlinDayOfWeek() && when {
                        w.ordinal == 0 -> true
                        rule.freq == Freq.MONTHLY || (rule.freq == Freq.YEARLY && byMonth.isNotEmpty()) -> ordinalMatches(w.ordinal, d, monthDays(d))
                        rule.freq == Freq.YEARLY -> ordinalMatches(w.ordinal, d, yearDays(d))
                        else -> true
                    }
                }) return false
            return true
        }
        // Walk whole periods from the one DTSTART is in.
        val first = when (rule.freq) {
            Freq.DAILY -> s
            Freq.WEEKLY -> weekOf(s)
            Freq.MONTHLY -> s.withDayOfMonth(1)
            else -> s.withDayOfYear(1)
        }
        val groups = LinkedHashMap<Long, MutableList<LocalDateTime>>()
        var d = first
        val lastDay = when (rule.freq) {
            Freq.WEEKLY -> weekOf(last).plusDays(6)
            Freq.MONTHLY -> last.withDayOfMonth(last.lengthOfMonth())
            Freq.YEARLY -> last.withDayOfYear(last.lengthOfYear())
            else -> last
        }
        while (!d.isAfter(lastDay)) {
            val k = key(d)
            if (k % rule.interval == 0L && matches(d)) groups.getOrPut(k) { ArrayList() } += d.atTime(start.toLocalTime())
            d = d.plusDays(1)
        }
        val out = ArrayList<LocalDateTime>()
        out += start
        for (list in groups.values) {
            val picked = if (rule.bySetPos.isEmpty()) list else rule.bySetPos.mapNotNull { p -> list.getOrNull(if (p > 0) p - 1 else list.size + p) }.distinct().sorted()
            out += picked.filter { it > start }
        }
        val until = rule.until
        val kept = out.filterIndexed { i, t ->
            i == 0 || when (until) {
                null -> true
                is Until.OnDate -> !t.toLocalDate().isAfter(until.date.toJavaLocalDate())
                is Until.Floating -> !t.isAfter(until.dateTime.j())
                is Until.AtInstant -> if (zone == null) !t.isAfter(LocalDateTime.ofInstant(until.instant.toJavaInstant(), java.time.ZoneOffset.UTC)) else !ZonedDateTime.of(t, zone).toInstant().isAfter(until.instant.toJavaInstant())
            }
        }
        // UNTIL cuts the sequence at the first occurrence past it; later ones never come back.
        val cut = out.drop(1).indexOfFirst { t -> t !in kept }.let { if (it < 0) out.size else it + 1 }
        val bounded = out.take(cut).filter { it.toLocalDate() <= last }
        return if (rule.count != null) bounded.take(rule.count) else bounded
    }

    private fun randomRule(r: Random, start: LocalDateTime): RecurrenceRule {
        val freq = listOf(Freq.DAILY, Freq.WEEKLY, Freq.MONTHLY, Freq.YEARLY)[r.nextInt(4)]
        fun <T> some(n: Int, gen: () -> T): List<T> = List(1 + r.nextInt(n)) { gen() }.distinct()
        val ordinals = freq == Freq.MONTHLY || freq == Freq.YEARLY
        val byDay = if (r.nextInt(3) == 0) some(3) {
            val ord = if (ordinals && r.nextBoolean()) listOf(1, 2, 3, 4, 5, -1, -2, -5)[r.nextInt(8)] else 0
            WeekdayNum(ord, DayOfWeek(1 + r.nextInt(7)))
        } else emptyList()
        val byMonthDay = if (r.nextInt(3) == 0) some(3) { listOf(1, 15, 28, 29, 30, 31, -1, -2, -29, -31)[r.nextInt(10)] } else emptyList()
        val byMonth = if (r.nextInt(3) == 0) some(3) { 1 + r.nextInt(12) } else emptyList()
        val byYearDay = if (freq == Freq.YEARLY && r.nextInt(6) == 0) some(2) { listOf(1, 60, 100, 365, 366, -1, -366)[r.nextInt(7)] } else emptyList()
        val bySetPos = if ((byDay.isNotEmpty() || byMonthDay.size > 1) && r.nextInt(3) == 0) some(2) { listOf(1, 2, -1, -2, 3)[r.nextInt(5)] } else emptyList()
        val count = if (r.nextInt(3) == 0) 1 + r.nextInt(40) else null
        val until = if (count == null && r.nextInt(3) == 0) {
            val u = start.plusDays(r.nextInt(2000).toLong()).plusMinutes(r.nextInt(1440).toLong())
            when (r.nextInt(3)) {
                0 -> Until.OnDate(u.toLocalDate().toKotlinLocalDate())
                1 -> Until.Floating(u.k())
                else -> Until.AtInstant(u.toInstant(java.time.ZoneOffset.UTC).toKotlinInstant())
            }
        } else null
        return RecurrenceRule(
            freq = freq,
            interval = 1 + r.nextInt(if (r.nextBoolean()) 2 else 5),
            count = count, until = until, byDay = byDay, byMonthDay = byMonthDay, byMonth = byMonth, byYearDay = byYearDay, bySetPos = bySetPos,
            wkst = if (r.nextBoolean()) DayOfWeek(1 + r.nextInt(7)) else null,
        )
    }

    @Test fun randomRulesMatchTheReference() {
        val r = Random(5545)
        val failures = ArrayList<String>()
        repeat(1200) {
            val start = LocalDate.of(1995 + r.nextInt(40), 1, 1).plusDays(r.nextInt(366).toLong())
                .atTime(LocalTime.of(r.nextInt(24), listOf(0, 15, 30, 59)[r.nextInt(4)]))
            val rule = randomRule(r, start)
            val zone = zones[r.nextInt(zones.size)]
            val last = start.toLocalDate().plusYears(6)
            val want = reference(rule, start, zone, last)
            val got = expand(rule, start, zone).takeWhile { it.toLocalDate() <= last }.toList()
            if (want != got && failures.size < 10) failures += "$rule from $start in $zone:\n  want ${want.take(12)}\n  got  ${got.take(12)}"
            // Starting the expansion later must not change what comes after.
            if (rule.count == null && want.size > 2) {
                val from = want[want.size / 2].minusMinutes(1)
                val skipped = expand(rule, start, zone, from).takeWhile { it.toLocalDate() <= last }.toList()
                if (skipped != want.filter { it >= from } && failures.size < 10) failures += "$rule from $start with from=$from differs"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** HOURLY and MINUTELY against a step-by-step walk. */
    @Test fun subDailyRulesMatchAStepByStepWalk() {
        val r = Random(42)
        val failures = ArrayList<String>()
        repeat(300) {
            val freq = if (r.nextBoolean()) Freq.HOURLY else Freq.MINUTELY
            val start = LocalDateTime.of(2024, 1 + r.nextInt(12), 1 + r.nextInt(28), r.nextInt(24), r.nextInt(60))
            val rule = RecurrenceRule(
                freq = freq,
                interval = 1 + r.nextInt(if (freq == Freq.HOURLY) 30 else 200),
                byHour = if (r.nextBoolean()) List(1 + r.nextInt(3)) { r.nextInt(24) }.distinct() else emptyList(),
                byMinute = if (r.nextBoolean()) List(1 + r.nextInt(3)) { r.nextInt(60) }.distinct() else emptyList(),
                byDay = if (r.nextInt(3) == 0) listOf(WeekdayNum(0, DayOfWeek(1 + r.nextInt(7)))) else emptyList(),
                byMonthDay = if (r.nextInt(4) == 0) listOf(1 + r.nextInt(28)) else emptyList(),
            )
            val unit = if (freq == Freq.HOURLY) ChronoUnit.HOURS else ChronoUnit.MINUTES
            val end = start.plusDays(40)
            val want = ArrayList<LocalDateTime>().apply { add(start) }
            var step = start.truncatedTo(unit)
            while (step < end) {
                val dayOk = (rule.byDay.isEmpty() || rule.byDay.any { it.day == step.dayOfWeek.toKotlinDayOfWeek() }) &&
                    (rule.byMonthDay.isEmpty() || step.dayOfMonth in rule.byMonthDay) &&
                    (rule.byHour.isEmpty() || step.hour in rule.byHour)
                if (dayOk) {
                    val times = if (freq == Freq.HOURLY) {
                        rule.byMinute.ifEmpty { listOf(start.minute) }.sorted().map { step.withMinute(it).withSecond(start.second) }
                    } else {
                        if (rule.byMinute.isEmpty() || step.minute in rule.byMinute) listOf(step.withSecond(start.second)) else emptyList()
                    }
                    want += times.filter { it > start && it < end }
                }
                step = step.plus(rule.interval.toLong(), unit)
            }
            val got = expand(rule, start).takeWhile { it < end }.toList()
            if (want != got && failures.size < 10) failures += "$rule from $start:\n  want ${want.take(10)}\n  got  ${got.take(10)}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** YEARLY;BYWEEKNO against java.time's own week numbering with WKST as the first day and four days making week 1. */
    @Test fun weekNumbersMatchJavaTime() {
        val r = Random(53)
        val failures = ArrayList<String>()
        repeat(300) {
            val wkst = DayOfWeek(1 + r.nextInt(7))
            val wf = java.time.temporal.WeekFields.of(wkst.toJavaDayOfWeek(), 4)
            val weeks = List(1 + r.nextInt(3)) { listOf(1, 2, 26, 52, 53, -1, -2, -53)[r.nextInt(8)] }.distinct()
            val days = if (r.nextBoolean()) List(1 + r.nextInt(2)) { WeekdayNum(0, DayOfWeek(1 + r.nextInt(7))) }.distinct() else emptyList()
            val interval = 1 + r.nextInt(3)
            val start = LocalDate.of(1990 + r.nextInt(40), 1, 1).plusDays(r.nextInt(365).toLong()).atTime(8, 0)
            val rule = RecurrenceRule(Freq.YEARLY, interval = interval, byWeekNo = weeks, byDay = days, wkst = wkst)
            val last = start.toLocalDate().plusYears(12)
            val want = ArrayList<LocalDateTime>().apply { add(start) }
            var d = start.toLocalDate().minusDays(10)
            while (d <= last) {
                val wy = d.get(wf.weekBasedYear())
                val w = d.get(wf.weekOfWeekBasedYear())
                val count = d.range(wf.weekOfWeekBasedYear()).maximum.toInt()
                val ok = (wy - start.year) % interval == 0 && wy >= start.year &&
                    weeks.any { it == w || it == w - count - 1 } && (days.isEmpty() || days.any { it.day == d.dayOfWeek.toKotlinDayOfWeek() })
                val t = d.atTime(start.toLocalTime())
                if (ok && t > start) want += t
                d = d.plusDays(1)
            }
            val got = expand(rule, start).takeWhile { it.toLocalDate() <= last }.toList()
            if (want != got && failures.size < 5) failures += "$rule from $start:\n  want ${want.take(10)}\n  got  ${got.take(10)}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    // ---- must not throw, must not hang ----

    private fun timed(label: String, limitMs: Long = 3000, block: () -> Unit) {
        val t0 = System.nanoTime()
        try {
            block()
        } catch (e: Exception) {
            throw AssertionError("$label threw $e", e)
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("$label took $ms ms", ms < limitMs)
    }

    @Test fun impossibleRulesEndQuickly() {
        val start = LocalDateTime.of(2024, 1, 1, 9, 0)
        for (text in listOf(
            "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=YEARLY;BYMONTH=4;BYMONTHDAY=31",
            "FREQ=YEARLY;BYYEARDAY=60;BYMONTHDAY=31",
            "FREQ=YEARLY;BYMONTHDAY=31;BYMONTH=2,4,6,9,11",
            "FREQ=MONTHLY;BYMONTHDAY=30;BYMONTH=2",
            "FREQ=MONTHLY;BYDAY=5MO;BYMONTHDAY=1",
            "FREQ=WEEKLY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=DAILY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=HOURLY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=MINUTELY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=SECONDLY;BYMONTH=2;BYMONTHDAY=30",
            "FREQ=MINUTELY;INTERVAL=2;BYMINUTE=1",
            "FREQ=YEARLY;BYWEEKNO=53;BYMONTH=6",
            "FREQ=YEARLY;BYSETPOS=366;BYDAY=MO",
        )) {
            timed(text) {
                val list = expand(RRuleCodec.parse(text), start).take(3).toList()
                assertEquals(text, listOf(start), list)
            }
        }
    }

    /** Found by fuzzing: a big INTERVAL walked LocalDate past year 999,999,999 and threw, or wrapped the year around. */
    @Test fun hugeIntervalsEndInsteadOfThrowing() {
        val start = LocalDateTime.of(2024, 3, 10, 2, 30)
        for (freq in Freq.entries) {
            for (interval in listOf(10_000, 100_000, 1_000_000, Int.MAX_VALUE)) {
                for (extra in listOf("", ";BYMONTH=2;BYMONTHDAY=30")) {
                    val text = "FREQ=${freq.name};INTERVAL=$interval$extra"
                    timed(text) {
                        val list = expand(RRuleCodec.parse(text), start).take(5).toList()
                        assertEquals(text, list.sorted(), list)
                        assertTrue(text, list.zipWithNext().all { (a, b) -> a < b })
                    }
                }
            }
        }
        timed("between on a huge interval") {
            val set = RecurrenceSet(start.k(), ZoneId.of("UTC").toKotlinTimeZone(), rules = listOf(RRuleCodec.parse("FREQ=YEARLY;INTERVAL=100000;BYMONTH=2;BYMONTHDAY=30")))
            assertEquals(emptyList<kotlinx.datetime.LocalDateTime>(), set.between(LocalDateTime.of(2030, 1, 1, 0, 0).k(), LocalDateTime.of(2031, 1, 1, 0, 0).k()))
        }
    }

    /** Found by fuzzing: BYWEEKNO is ignored outside YEARLY, but it still switched off the start-day default, so MONTHLY ran daily. */
    @Test fun ignoredWeekNumberKeepsTheDefaults() {
        val start = LocalDateTime.of(2024, 1, 15, 9, 0)
        val plain = expand(RRuleCodec.parse("FREQ=MONTHLY"), start).take(6).toList()
        assertEquals(plain, expand(RRuleCodec.parse("FREQ=MONTHLY;BYWEEKNO=20"), start).take(6).toList())
        val weekly = expand(RRuleCodec.parse("FREQ=WEEKLY"), start).take(6).toList()
        assertEquals(weekly, expand(RRuleCodec.parse("FREQ=WEEKLY;BYWEEKNO=3"), start).take(6).toList())
    }

    @Test fun dstDayKeepsTheWallClock() {
        // 02:30 does not exist on 10 March 2024 in New York; the rule still names it, and the
        // caller shifts it to 03:30 when it puts it in the zone, as RFC 5545 says.
        val ny = ZoneId.of("America/New_York")
        val list = expand(RRuleCodec.parse("FREQ=DAILY;COUNT=4"), LocalDateTime.of(2024, 3, 8, 2, 30), ny).toList()
        assertTrue(list.all { it.toLocalTime() == LocalTime.of(2, 30) })
        assertEquals(LocalTime.of(3, 30), ZonedDateTime.of(list[2], ny).toLocalTime())
        // UNTIL as an instant in the zone, right at an occurrence across the change, keeps it.
        val until = ZonedDateTime.of(LocalDateTime.of(2024, 3, 11, 2, 30), ny).toInstant()
        val cut = expand(RecurrenceRule(Freq.DAILY, until = Until.AtInstant(until.toKotlinInstant())), LocalDateTime.of(2024, 3, 8, 2, 30), ny).toList()
        assertEquals(4, cut.size)
    }

    // ---- the codec ----

    private val pieces = listOf(
        "FREQ=DAILY", "FREQ=weekly", "freq=MONTHLY", "FREQ=YEARLY", "FREQ=HOURLY", "FREQ=MINUTELY", "FREQ=SECONDLY", "FREQ=", "FREQ=FORTNIGHTLY",
        "INTERVAL=0", "INTERVAL=-1", "INTERVAL=2", "INTERVAL=99999999999", "INTERVAL=+3", "INTERVAL=",
        "COUNT=0", "COUNT=-5", "COUNT=3", "COUNT=2147483647", "COUNT=9999999999", "COUNT=",
        "UNTIL=20261231", "UNTIL=20261231T235959Z", "UNTIL=20261231T235959", "UNTIL=", "UNTIL=2026-12-31", "UNTIL=20261340", "UNTIL=Z", "UNTIL=20260230",
        "BYDAY=MO,TU", "BYDAY=1MO,-1FR", "BYDAY=+2TU", "BYDAY=XX", "BYDAY=0MO", "BYDAY=54MO", "BYDAY=", "byday=we", "BYDAY=MO,,TU",
        "BYMONTHDAY=31", "BYMONTHDAY=-31", "BYMONTHDAY=0", "BYMONTHDAY=32", "BYMONTHDAY=1,15,-1",
        "BYMONTH=2", "BYMONTH=13", "BYMONTH=0", "BYMONTH=5L", "BYYEARDAY=366", "BYYEARDAY=-1", "BYYEARDAY=367",
        "BYWEEKNO=53", "BYWEEKNO=-1", "BYWEEKNO=54", "BYSETPOS=-1", "BYSETPOS=0", "BYSETPOS=1,2",
        "BYHOUR=25", "BYHOUR=9,17", "BYMINUTE=60", "BYMINUTE=0,30", "BYSECOND=60", "BYSECOND=61",
        "WKST=SU", "WKST=XX", "WKST=", "X-FOO=bar", "=", "NOEQUALS", "", " ", ";", "RSCALE=GREGORIAN", "SKIP=FORWARD",
    )

    @Test fun malformedRulesOnlyEverFailCleanly() {
        val r = Random(7)
        repeat(20_000) {
            val parts = List(1 + r.nextInt(6)) { pieces[r.nextInt(pieces.size)] }
            var text = parts.joinToString(";")
            if (r.nextInt(5) == 0) text = "RRULE:$text"
            if (r.nextInt(5) == 0) text += ";"
            if (r.nextInt(10) == 0 && text.isNotEmpty()) text = text.substring(0, r.nextInt(text.length))
            val rule = try {
                RRuleCodec.parse(text)
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: Exception) {
                fail("\"$text\" threw $e instead of IllegalArgumentException")
                null
            }
            assertEquals(text, rule, RRuleCodec.parseOrNull(text))
            if (rule != null) {
                assertEquals(text, rule, RRuleCodec.parse(RRuleCodec.format(rule)))
                val start = LocalDateTime.of(2024, 1, 31, 9, 0)
                timed(text, 5000) {
                    val list = expand(rule, start, ZoneId.of("Europe/Berlin")).take(50).toList()
                    assertEquals(text, start, list.first())
                    assertTrue(text, list.zipWithNext().all { (a, b) -> a < b })
                    rule.count?.let { assertTrue(text, list.size <= it) }
                }
            }
        }
    }

    /** A DTSTART with a fraction of a second kept it on the first occurrence only, which then matched no EXDATE. */
    @Test fun subSecondStartsAreWholeSeconds() {
        val start = LocalDateTime.of(2026, 1, 5, 9, 0, 0, 123_456_789)
        val whole = start.withNano(0)
        val daily = RecurrenceRule(Freq.DAILY, count = 3)
        assertEquals(listOf(whole, whole.plusDays(1), whole.plusDays(2)), expand(daily, start).toList())
        // The first occurrence can be excluded and overridden like the rest.
        assertEquals(listOf(whole.plusDays(1), whole.plusDays(2)), RecurrenceSet(start.k(), rules = listOf(daily), exdates = setOf(whole.k())).occurrences().map { it.j() }.toList())
        assertEquals(listOf(whole, whole.plusDays(2)), RecurrenceSet(whole.k(), rules = listOf(daily), exdates = setOf(whole.plusDays(1).withNano(5).k())).occurrences().map { it.j() }.toList())
        // An RDATE equal but for its nanos is the same occurrence, not a second one.
        assertEquals(3, RecurrenceSet(start.k(), rules = listOf(daily), rdates = listOf(whole.plusDays(1).withNano(7).k())).occurrences().count())
        val secondly = RecurrenceRule(Freq.SECONDLY, interval = 30, count = 3)
        assertEquals(listOf(whole, whole.plusSeconds(30), whole.plusSeconds(60)), expand(secondly, start).toList())
    }

    /** Found by the ICS pass: an EXRULE's expansion began with DTSTART like any rule's, so DTSTART was always excluded. */
    @Test fun anExruleExcludesTheStartOnlyWhenItMatchesIt() {
        val monday = LocalDateTime.of(2026, 1, 5, 9, 0)
        val daily = RecurrenceRule(Freq.DAILY, count = 4)
        val tuesdays = RecurrenceRule(Freq.WEEKLY, byDay = listOf(WeekdayNum(0, DayOfWeek.TUESDAY)))
        assertEquals(listOf(monday, monday.plusDays(2), monday.plusDays(3)), RecurrenceSet(monday.k(), rules = listOf(daily), exrules = listOf(tuesdays)).occurrences().map { it.j() }.toList())
        val mondays = RecurrenceRule(Freq.WEEKLY, byDay = listOf(WeekdayNum(0, DayOfWeek.MONDAY)))
        assertEquals(listOf(monday.plusDays(1), monday.plusDays(2), monday.plusDays(3)), RecurrenceSet(monday.k(), rules = listOf(daily), exrules = listOf(mondays)).occurrences().map { it.j() }.toList())
        // COUNT on an EXRULE counts its own matches, not a DTSTART it does not name.
        val oneTuesday = RecurrenceRule(Freq.WEEKLY, count = 1, byDay = listOf(WeekdayNum(0, DayOfWeek.TUESDAY)))
        assertEquals(listOf(monday, monday.plusDays(2), monday.plusDays(3)), RecurrenceSet(monday.k(), rules = listOf(daily), exrules = listOf(oneTuesday)).occurrences().map { it.j() }.toList())
        // The plain expansion still always starts at DTSTART.
        assertEquals(monday, expand(tuesdays, monday).first())
    }
}

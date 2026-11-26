package com.wasimaster.wmsuite.whenparse

import com.wasimaster.wmsuite.calendar.Freq
import com.wasimaster.wmsuite.calendar.RecurrenceRule
import com.wasimaster.wmsuite.calendar.Until
import com.wasimaster.wmsuite.calendar.WeekdayNum
import com.wasimaster.wmsuite.time.MIDNIGHT
import com.wasimaster.wmsuite.time.Math2
import com.wasimaster.wmsuite.time.NOON
import com.wasimaster.wmsuite.time.atStartOfDay
import com.wasimaster.wmsuite.time.atTime
import com.wasimaster.wmsuite.time.between
import com.wasimaster.wmsuite.time.isAfter
import com.wasimaster.wmsuite.time.isBefore
import com.wasimaster.wmsuite.time.minusDays
import com.wasimaster.wmsuite.time.minusHours
import com.wasimaster.wmsuite.time.minusMonths
import com.wasimaster.wmsuite.time.minusWeeks
import com.wasimaster.wmsuite.time.nextOrSame
import com.wasimaster.wmsuite.time.of
import com.wasimaster.wmsuite.time.ofMinutes
import com.wasimaster.wmsuite.time.plus
import com.wasimaster.wmsuite.time.plusDays
import com.wasimaster.wmsuite.time.plusHours
import com.wasimaster.wmsuite.time.plusMinutes
import com.wasimaster.wmsuite.time.plusMonths
import com.wasimaster.wmsuite.time.plusWeeks
import com.wasimaster.wmsuite.time.plusYears
import com.wasimaster.wmsuite.time.previousOrSame
import com.wasimaster.wmsuite.time.toDays
import com.wasimaster.wmsuite.time.toLocalDate
import com.wasimaster.wmsuite.time.toLocalTime
import com.wasimaster.wmsuite.time.toMinutes
import com.wasimaster.wmsuite.time.value
import com.wasimaster.wmsuite.time.withDayOfMonth
import com.wasimaster.wmsuite.time.withDayOfYear
import com.wasimaster.wmsuite.time.withHour
import com.wasimaster.wmsuite.time.withNano
import com.wasimaster.wmsuite.time.withSecond
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.time.Duration

/** What a part of the text was read as, for highlighting it while typing. */
enum class SpanKind { DATE, TIME, DURATION, REPEAT, REMINDER, LOCATION, ALL_DAY }

/** [start] to [end] (exclusive) of the original text. */
data class Span(val start: Int, val end: Int, val kind: SpanKind)

/** An event read out of a line of text. Times are wall times; the caller gives the zone. */
data class Parsed(
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val endDate: LocalDate?,
    val endTime: LocalTime?,
    val duration: Duration?,
    val allDay: Boolean,
    val rule: RecurrenceRule?,
    val reminders: List<Int>,
    val location: String?,
    val spans: List<Span>,
    /** Other readings of an unclear date ("next Friday" as this week's Friday too). */
    val alternatives: List<LocalDate>,
    val language: String,
) {
    val found: Boolean get() = spans.isNotEmpty()

    /** The start, when the text said when; a time with no day is today if still to come, else tomorrow. */
    fun start(now: LocalDateTime): LocalDateTime? {
        val d = date ?: if (time != null) (if (time.isAfter(now.toLocalTime())) now.toLocalDate() else now.toLocalDate().plusDays(1)) else return null
        return d.atTime(time ?: LocalTime.MIDNIGHT)
    }

    /** The end: an end time, a length, or [defaultLength]. */
    fun end(now: LocalDateTime, defaultLength: Duration): LocalDateTime? {
        val s = start(now) ?: return null
        if (allDay || time == null) return (endDate ?: s.toLocalDate()).plusDays(1).atStartOfDay()
        endTime?.let { e -> val d = endDate ?: s.toLocalDate(); return d.atTime(e).let { if (!it.isAfter(s)) it.plusDays(1) else it } }
        return s.plus(duration ?: defaultLength)
    }
}

data class Options(
    /** 5/12 is the 5th of December when true, May 12th when false. */
    val dayFirst: Boolean = true,
    val firstDay: DayOfWeek = DayOfWeek.MONDAY,
)

internal data class Tok(val text: String, val start: Int, val end: Int) {
    val k: String = fold(text).trimEnd('.', '!', '?', ':', ';').ifEmpty { fold(text) }
    val num: Int? = k.toIntOrNull()
    val isCap: Boolean = text.firstOrNull()?.isUpperCase() == true
}

/** Reads text into an event, by the words of [PACKS]. Deterministic: same text, same clock, same answer. */
object When {
    // The number alternative only ever takes the whole run of digits: a shorter run is followed by
    // a digit, which the lookahead refuses anyway, and trying every length made a long run of
    // digits crawl. The (?!\d) right after the run says so at once, as a possessive \d++ did
    // before; JavaScript's regex has no possessive quantifier.
    private val TOKEN = Regex(
        "\\d{4}-\\d{2}-\\d{2}" + "|\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?" + "|\\d{1,2}[:.h]\\d{2}(?:\\s?[ap]\\.?m\\.?)?" +
            "|\\d+(?!\\d)(?:st|nd|rd|th|er|e|\\.)?(?:[ap]\\.?m\\.?|h|hrs?|mins?|m|d|w)?(?![\\p{L}\\d])" + "|\\p{L}[\\p{L}\\p{M}'’.-]*" + "|@|[-–,&]",
        RegexOption.IGNORE_CASE,
    )

    fun parse(text: String, now: LocalDateTime, language: String = "en", options: Options = Options()): Parsed {
        val pack = PACKS[language] ?: EN
        val toks = TOKEN.findAll(text).flatMap { split(it.value, it.range.first, pack) }.toList()
        return Run(text, toks, pack, now, options).go()
    }

    /**
     * [TOKEN] keeps a hyphen inside a word, for "all-day" and "après-midi", which made "Mon-Wed"
     * one word that was no day; with "Mon–Wed" it read as a range. Two days either side are split.
     */
    private fun split(value: String, start: Int, pack: Pack): List<Tok> {
        val h = value.indexOf('-')
        if (h > 0 && h < value.length - 1 && value.indexOf('-', h + 1) < 0) {
            val a = fold(value.substring(0, h)).trimEnd('.')
            val b = fold(value.substring(h + 1)).trimEnd('.')
            if (a in pack.weekdays && b in pack.weekdays) {
                return listOf(Tok(value.substring(0, h), start, start + h), Tok("-", start + h, start + h + 1), Tok(value.substring(h + 1), start + h + 1, start + value.length))
            }
        }
        return listOf(Tok(value, start, start + value.length))
    }

    /** Tries every pack and keeps the reading that understood most of the text. */
    fun parseAny(text: String, now: LocalDateTime, preferred: String, options: Options = Options()): Parsed {
        val first = parse(text, now, preferred, options)
        return (listOf(first) + PACKS.keys.filter { it != preferred }.map { parse(text, now, it, options) })
            .maxBy { p -> p.spans.sumOf { it.end - it.start } * 10 + if (p.language == preferred) 1 else 0 }
    }
}

private class Run(val text: String, val t: List<Tok>, val p: Pack, val now: LocalDateTime, val o: Options) {
    val n = t.size
    val used = BooleanArray(n)
    val spans = ArrayList<Span>()
    val today: LocalDate = now.toLocalDate()

    var date: LocalDate? = null
    var endDate: LocalDate? = null
    var time: LocalTime? = null
    var endTime: LocalTime? = null
    var duration: Duration? = null
    var allDay = false
    var evening = false
    /** The date was "tonight", not just an evening: an hour after midnight belongs to it. */
    var tonight = false
    /** "tonight at 1": the start is in the small hours after tonight's midnight. */
    var late = false
    var partTime: LocalTime? = null
    /** The end time had its half of the day said ("17 Uhr", "6pm"): an evening must not move it. */
    var endFixed = false
    var location: String? = null
    val reminders = ArrayList<Int>()
    val alternatives = ArrayList<LocalDate>()
    var freq: Freq? = null
    var interval = 1
    var byDay: List<DayOfWeek> = emptyList()
    var until: LocalDate? = null
    var count: Int? = null

    fun k(i: Int) = if (i in 0 until n) t[i].k else ""
    fun free(i: Int) = i in 0 until n && !used[i]

    /** Length of the longest phrase of [set] at [i], 0 if none. */
    fun phrase(i: Int, set: Set<String>): Int {
        var best = 0
        for (ph in set) {
            val w = ph.split(' ')
            if (i + w.size > n || w.size <= best) continue
            if (w.indices.all { j -> free(i + j) && t[i + j].k == w[j] }) best = w.size
        }
        return best
    }

    val kinds = arrayOfNulls<SpanKind>(n)

    fun mark(from: Int, len: Int, kind: SpanKind) {
        if (len <= 0) return
        for (j in from until from + len) { used[j] = true; kinds[j] = kind }
        spans += Span(t[from].start, t[from + len - 1].end, kind)
    }

    fun number(i: Int): Int? = if (!free(i)) null else t[i].num ?: p.numbers[t[i].k] ?: if (t[i].k in p.an) 1 else null

    // ---- times ----

    data class T(val time: LocalTime, val len: Int, val explicit: Boolean, val meridiem: Boolean)

    private val clock = Regex("^(\\d{1,2})(?:[:.h](\\d{2}))?\\s?(?:([ap])\\.?m?\\.?)?$")
    private val hourOnly = Regex("^(\\d{1,2})h$")

    fun time(i: Int, bare: Boolean): T? {
        if (!free(i)) return null
        val tok = t[i]
        if (tok.k in p.noon) return T(LocalTime.NOON, 1, true, true)
        if (tok.k in p.midnight) return T(LocalTime.MIDNIGHT, 1, true, true)
        // "halb 8" is half an hour before 8, not after it; "halb eins" is 12:30.
        if (p.code == "de" && tok.k == "halb") {
            val next = number(i + 1)?.takeIf { it in 1..24 } ?: return null
            val len = if (free(i + 2) && t[i + 2].k in p.hourWord) 3 else 2
            return T(LocalTime.of(if (next == 1) 12 else next - 1, 30), len, true, next > 12)
        }
        var len = 1
        var h: Int; var m = 0; var ap: Char? = null; var explicit = false
        val word = p.numbers[tok.k]
        val match = clock.find(tok.k)
        when {
            hourOnly.matches(tok.k) && p.code != "en" && tok.k.removeSuffix("h").toInt() <= 24 -> { h = tok.k.removeSuffix("h").toInt(); explicit = true }
            match != null -> {
                h = match.groupValues[1].toInt(); m = match.groupValues[2].ifEmpty { "0" }.toInt()
                ap = match.groupValues[3].firstOrNull()
                explicit = match.groupValues[2].isNotEmpty() || ap != null
            }
            word != null -> h = word
            else -> return null
        }
        if (ap == null && free(i + 1)) {
            val nk = t[i + 1].k
            when {
                nk in p.am || nk == "a.m" -> { ap = 'a'; len++ }
                nk in p.pm || nk == "p.m" -> { ap = 'p'; len++ }
                nk in p.hourWord -> { explicit = true; len++ }
            }
            if (ap != null) explicit = true
            // "17 h 30", "um 7 Uhr 30"
            if (len == 2 && ap == null && free(i + 2) && t[i + 2].num?.let { it in 0..59 && t[i + 2].text.length == 2 } == true) { m = t[i + 2].num!!; len++ }
        }
        if (!explicit && !bare) return null
        if (word != null && !explicit) return null
        if (h > 24 || m > 59) return null
        if (ap == 'p' && h < 12) h += 12
        if (ap == 'a' && h == 12) h = 0
        return T(LocalTime.of(h % 24, m), len, explicit, ap != null || h > 12 || h == 0 || tok.k.startsWith("0"))
    }

    /** An hour with no am or pm, read the way people mean it: "at 3" in the afternoon, "at 8" in the morning. */
    fun guess(x: T): LocalTime {
        // "tonight at 12" is midnight and "tonight at 1" one in the morning: tonight is after dark.
        if (tonight && !x.meridiem && x.time.hour == 12) return x.time.withHour(0)
        if (tonight && !x.meridiem && x.time.hour in 1..4) return x.time
        if (x.meridiem || x.time.hour >= 12) return x.time
        val h = x.time.hour
        return if (evening || h in 1..6) x.time.plusHours(12) else x.time
    }

    // ---- dates ----

    fun weekday(i: Int): DayOfWeek? = if (free(i)) p.weekdays[t[i].k] else null

    fun upcoming(d: DayOfWeek, from: LocalDate = today) = from.nextOrSame(d)

    fun nextWeeks(d: DayOfWeek): LocalDate {
        val startNext = today.previousOrSame(o.firstDay).plusWeeks(1)
        return startNext.nextOrSame(d).let { if (it.isAfter(startNext.plusDays(6))) it.minusWeeks(1) else it }
    }

    private val ordinal = Regex("^(\\d{1,2})(?:st|nd|rd|th|er|e|\\.)?$")

    fun dayNum(i: Int): Int? = if (free(i)) ordinal.find(t[i].k)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 } else null

    fun year(i: Int): Int? = if (free(i)) t[i].num?.takeIf { it in 1900..2200 } else null

    fun ofDate(y: Int?, mo: Int, d: Int): LocalDate? {
        if (y != null) return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
        // No year: the next time the day comes round, which for 29 February can be up to 8 years off.
        for (yy in today.year..today.year + 8) {
            val r = runCatching { LocalDate.of(yy, mo, d) }.getOrNull() ?: continue
            if (!r.isBefore(today)) return r
        }
        return null
    }

    data class D(val date: LocalDate, val len: Int, val alt: LocalDate? = null, val evening: Boolean = false)

    fun dateAt(i: Int): D? {
        if (!free(i)) return null
        var l: Int
        l = phrase(i, p.dayAfter); if (l > 0) return D(today.plusDays(2), l)
        l = phrase(i, p.tonight); if (l > 0) return D(today, l, evening = true)
        l = phrase(i, p.today); if (l > 0) return D(today, l)
        l = phrase(i, p.tomorrow); if (l > 0) return D(today.plusDays(1), l)
        l = phrase(i, p.yesterday); if (l > 0) return D(today.minusDays(1), l)
        val tk = t[i].k
        // ISO and numbers
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(tk)?.let { m -> return runCatching { D(LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()), 1) }.getOrNull() }
        Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?$").find(tk)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            val (d, mo) = if (o.dayFirst) a to b else b to a
            // 3/4 is 3 April to most of the world and 4 March to the US: offer the other one.
            val other = if (a != b && a <= 12 && b <= 12) ofDate(y, d, mo) else null
            return ofDate(y, mo, d)?.let { D(it, 1, alt = other?.takeIf { x -> x != it }) }
        }
        // "next Monday", "this Friday", "Monday next"
        val nx = phrase(i, p.next)
        val th = if (nx == 0) phrase(i, p.thisWord) else 0
        val j = i + nx + th
        weekday(j)?.let { wd ->
            val after = if (nx == 0 && th == 0) phrase(j + 1, p.nextAfter) else 0
            return when {
                nx > 0 || after > 0 -> nextWeeks(wd).let { D(it, nx + 1 + after, alt = upcoming(wd, today.plusDays(1)).takeIf { a -> a != it }) }
                else -> D(upcoming(wd), th + 1)
            }
        }
        if (nx > 0 || th > 0) {
            val w = phrase(j, p.week)
            if (w > 0) return D(if (nx > 0) today.previousOrSame(o.firstDay).plusWeeks(1) else today, nx + th + w)
            val we = phrase(j, p.weekend)
            if (we > 0) return D(upcoming(DayOfWeek.SATURDAY).let { if (nx > 0 && it.isBefore(today.plusDays(7)) && today.dayOfWeek != DayOfWeek.SATURDAY && today.dayOfWeek != DayOfWeek.SUNDAY) it.plusWeeks(1) else it }, nx + th + we)
            if (free(j) && p.units[t[j].k] == Unit.MONTH) return D(today.withDayOfMonth(1).plusMonths(if (nx > 0) 1 else 0).let { if (nx == 0) today else it }, nx + th + 1)
            if (free(j) && p.units[t[j].k] == Unit.YEAR && nx > 0) return D(today.withDayOfYear(1).plusYears(1), nx + 1)
        }
        // "in 3 days", "in two weeks"
        val inn = phrase(i, p.inWord)
        if (inn > 0) {
            val num = number(i + inn)
            val unit = if (num != null && free(i + inn + 1)) p.units[t[i + inn + 1].k] else null
            if (num != null && unit != null && unit != Unit.MINUTE && unit != Unit.HOUR) {
                // "in 999999999 years" is past what LocalDate holds: not a date, then.
                runCatching { when (unit) { Unit.DAY -> today.plusDays(num.toLong()); Unit.WEEK -> today.plusWeeks(num.toLong()); Unit.MONTH -> today.plusMonths(num.toLong()); else -> today.plusYears(num.toLong()) } }
                    .getOrNull()?.let { return D(it, inn + 2) }
            }
        }
        // "December 5th 2026", "Dec 5", "5 December", "5th of December", "5. Dezember", "5 de diciembre"
        if (free(i)) p.months[tk]?.let { mo ->
            dayNum(i + 1)?.let { d -> val y = year(i + 2); return ofDate(y, mo, d)?.let { D(it, if (y != null) 3 else 2) } }
        }
        dayNum(i)?.let { d ->
            var j2 = i + 1
            j2 += phrase(j2, p.ofWord)
            if (free(j2)) p.months[t[j2].k]?.let { mo ->
                val y = year(j2 + 1)
                return ofDate(y, mo, d)?.let { D(it, j2 - i + 1 + if (y != null) 1 else 0) }
            }
        }
        // "the 5th"
        // "the 32nd" fits the pattern but is no day: dayNum is null and it stays text.
        if (tk == "the" && free(i + 1) && Regex("^\\d{1,2}(st|nd|rd|th)$").matches(t[i + 1].k)) dayNum(i + 1)?.let { d ->
            var c = today.withDayOfMonth(1)
            repeat(13) {
                val x = runCatching { c.withDayOfMonth(d) }.getOrNull()
                if (x != null && !x.isBefore(today)) return D(x, 2)
                c = c.plusMonths(1)
            }
        }
        return null
    }

    // ---- rules, in the order they claim words ----

    fun reminderAt(i: Int): Boolean {
        val r = phrase(i, p.remind)
        if (r > 0) {
            var j = i + r
            // "remind me", "reminder of"
            while (free(j) && t[j].k in setOf("me", "mich", "me", "moi", "of", "de", "a")) j++
            val num = number(j)
            val unit = if (num != null && free(j + 1)) p.units[t[j + 1].k] else compact(j)?.second
            val amount = if (unit != null && num != null && free(j + 1) && p.units.containsKey(t[j + 1].k)) num else compact(j)?.first ?: num
            // A month or a year has no fixed length in minutes; such a reminder is not read.
            if (amount != null && unit != null && unit in setOf(Unit.MINUTE, Unit.HOUR, Unit.DAY, Unit.WEEK)) {
                val len = (if (compact(j) != null) 1 else 2)
                var end = j + len
                end += phrase(end, p.before)
                reminders += reminderMinutes(amount, unit)
                mark(i, end - i, SpanKind.REMINDER)
                return true
            }
            return false
        }
        // "10 min before", "1 hour reminder"
        val c = compact(i)
        val num = c?.first ?: number(i)
        val unit = c?.second ?: if (num != null && free(i + 1)) p.units[t[i + 1].k] else null
        if (num != null && unit != null && unit in setOf(Unit.MINUTE, Unit.HOUR, Unit.DAY, Unit.WEEK)) {
            val len = if (c != null) 1 else 2
            val after = phrase(i + len, p.before) + phrase(i + len, p.remind)
            if (after > 0) {
                reminders += reminderMinutes(num, unit)
                mark(i, len + after, SpanKind.REMINDER)
                return true
            }
        }
        return false
    }

    /** In Long: "for 2147483647 hours" overflowed an Int into a negative length. */
    fun minutes(n: Int, u: Unit): Long = n.toLong() * when (u) { Unit.MINUTE -> 1; Unit.HOUR -> 60; Unit.DAY -> 1440; Unit.WEEK -> 10080; else -> 1 }

    fun reminderMinutes(n: Int, u: Unit): Int = minutes(n, u).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** "2h", "90min", "30m" as one token. */
    fun compact(i: Int): Pair<Int, Unit>? {
        if (!free(i)) return null
        val m = Regex("^(\\d+)(h|hrs?|mins?|m|d|w)$").find(t[i].k) ?: return null
        val unit = p.units[m.groupValues[2]] ?: EN.units[m.groupValues[2]] ?: return null
        return (m.groupValues[1].toIntOrNull() ?: return null) to unit
    }

    fun allDayAt(i: Int): Boolean {
        val l = phrase(i, p.allDay)
        if (l == 0) return false
        allDay = true
        mark(i, l, SpanKind.ALL_DAY)
        return true
    }

    fun repeatAt(i: Int): Boolean {
        p.daily[k(i)]?.takeIf { free(i) }?.let { u ->
            freq = freqOf(u); if (k(i) == "fortnightly") interval = 2
            var len = 1
            // "weekly on mondays"
            if (u == Unit.WEEK && phrase(i + 1, p.on) > 0) weekdays(i + 2)?.let { (days, l) -> byDay = days; len += 1 + l }
            mark(i, len, SpanKind.REPEAT)
            untilAt(i + len)
            return true
        }
        val e = phrase(i, p.every)
        if (e > 0) {
            var j = i + e
            // Kept aside until the phrase reads: "every other page" must not leave INTERVAL=2 for a later "daily".
            var iv = interval
            val oth = phrase(j, p.other)
            if (oth > 0) { iv = 2; j += oth }
            number(j)?.takeIf { it > 1 && free(j + 1) && p.units.containsKey(t[j + 1].k) }?.let { iv = it; j++ }
            when {
                phrase(j, p.weekdaysWord) > 0 -> { freq = Freq.WEEKLY; byDay = DayOfWeek.entries.take(5); j += phrase(j, p.weekdaysWord) }
                phrase(j, p.weekend) > 0 -> { freq = Freq.WEEKLY; byDay = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY); j += phrase(j, p.weekend) }
                weekdays(j) != null -> { val (d, l) = weekdays(j)!!; freq = Freq.WEEKLY; byDay = d; j += l }
                free(j) && p.units[t[j].k] in setOf(Unit.DAY, Unit.WEEK, Unit.MONTH, Unit.YEAR) -> {
                    freq = freqOf(p.units[t[j].k]!!); j++
                    if (freq == Freq.WEEKLY) { val on = phrase(j, p.on); weekdays(j + on)?.let { (d, l) -> byDay = d; j += on + l } }
                }
                else -> return false
            }
            interval = iv
            mark(i, j - i, SpanKind.REPEAT)
            untilAt(j)
            return true
        }
        // "on Mondays", "mondays": a plural weekday repeats.
        val on = phrase(i, p.on)
        val pl = i + on
        // A full name with an s ("mondays", "lundis"), not "tues" or "thurs", whose stems are days too.
        if (free(pl) && t[pl].k.endsWith("s") && t[pl].k.length > 5 && p.weekdays[t[pl].k] != null && p.weekdays[t[pl].k.removeSuffix("s")] != null) {
            val (d, l) = weekdays(pl) ?: return false
            freq = Freq.WEEKLY; byDay = d
            mark(i, on + l, SpanKind.REPEAT)
            untilAt(pl + l)
            return true
        }
        return false
    }

    val timesWords = setOf("times", "mal", "veces", "fois")

    fun freqOf(u: Unit) = when (u) { Unit.DAY -> Freq.DAILY; Unit.WEEK -> Freq.WEEKLY; Unit.MONTH -> Freq.MONTHLY; else -> Freq.YEARLY }

    /** "Monday and Thursday", "mon, wed, fri". */
    fun weekdays(i: Int): Pair<List<DayOfWeek>, Int>? {
        val first = weekday(i) ?: return null
        // "Mon-Fri": every day from the one to the other, not the first alone.
        if (free(i + 1) && t[i + 1].k in setOf("-", "–")) weekday(i + 2)?.let { last ->
            return (0L..((last.value - first.value + 7) % 7).toLong()).map { first.plus(it) } to 3
        }
        val out = mutableListOf(first)
        var j = i + 1
        while (true) {
            val a = phrase(j, p.and)
            val d = weekday(j + a) ?: break
            out += d; j += a + 1
        }
        return out.distinct() to (j - i)
    }

    fun untilAt(i: Int) {
        val u = phrase(i, p.until)
        // The last end said wins: RecurrenceRule takes a COUNT or an UNTIL, never both.
        if (u > 0) dateAt(i + u)?.let { d -> until = d.date; count = null; mark(i, u + d.len, SpanKind.REPEAT); return }
        // "for 6 weeks", "10 times"
        val f = phrase(i, p.forWord)
        val num = number(i + f)
        // COUNT must be at least 1: "0 times" is no end.
        if (num != null && num > 0 && free(i + f + 1)) {
            val tk = t[i + f + 1].k
            if (tk in timesWords) { count = num; until = null; mark(i, f + 2, SpanKind.REPEAT); return }
            val unit = p.units[tk]
            // "every year for 3 hours" is a length: an hour is no repeat unit, though freqOf reads it as YEARLY.
            if (f > 0 && unit != null && unit != Unit.MINUTE && unit != Unit.HOUR && freq != null && freqOf(unit) == freq) {
                count = (num.toLong() * (if (byDay.size > 1) byDay.size else 1)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                until = null
                mark(i, f + 2, SpanKind.REPEAT)
            }
        }
    }

    fun rangeAt(i: Int): Boolean {
        if (time != null) return false
        val lead = phrase(i, p.from).takeIf { it > 0 } ?: phrase(i, p.between)
        val a = time(i + lead, bare = true) ?: return false
        // "Partido 3-5 al mediodía": the 5 ends a score, it starts no range.
        if (lead == 0 && i >= 2 && free(i - 1) && t[i - 1].k in setOf("-", "–") && t[i - 2].num != null) return false
        // "Dec 5 - 8 pm": the 5 is the day of the month before it, not the start of "5-8pm".
        if (lead == 0 && !a.explicit && i > 0 && p.months.containsKey(t[i - 1].k)) return false
        val mid = i + lead + a.len
        val sep = phrase(mid, p.to).takeIf { it > 0 } ?: if (lead > 0) phrase(mid, p.and) else 0
        if (sep == 0) return false
        val b = time(mid + sep, bare = true) ?: return false
        val after = mid + sep + b.len
        // "Lunch 11-1", "9-5": two bare hours that cross noon are times; "3-5" stays a score.
        val crossesNoon = a.time.hour in 7..11 && b.time.hour in 1..6 && !(free(after) && p.units.containsKey(t[after].k))
        if (!a.explicit && !b.explicit && lead == 0 && !crossesNoon) return false
        // "du 5 au 8 décembre", "from 5 to 8 of December": days, not hours.
        val month = after + phrase(after, p.ofWord)
        if (free(month) && p.months.containsKey(t[month].k)) return false
        var s = a.time; var e = b.time
        when {
            b.meridiem && !a.meridiem -> {
                // "5-6pm": the start takes the end's half of the day when that keeps it before the end.
                val shifted = if (b.time.hour >= 12 && s.hour < 12) s.plusHours(12) else s
                s = if (shifted.isBefore(e)) shifted else s
            }
            // "11am-2" ends at 2 in the afternoon, not 15 hours later; "10pm-2" still runs overnight.
            a.meridiem && !b.meridiem -> if (e.hour < 12 && !e.isAfter(s) && e.plusHours(12).isAfter(s)) e = e.plusHours(12)
            !a.meridiem && !b.meridiem -> { s = guess(a); e = if (guess(b).isAfter(s)) guess(b) else b.time.plusHours(12) }
        }
        time = s; endTime = e; endFixed = b.meridiem
        mark(i, after - i, SpanKind.TIME)
        // "from 8 to 10 in the evening", "de 9 a 11 de la mañana", where "mañana" is no tomorrow.
        partAfter(after)
        return true
    }

    fun timeAt(i: Int): Boolean {
        if (time != null) return false
        val at = phrase(i, p.at)
        // "Doctor Tue 9": a bare hour right after the day.
        val afterDate = at == 0 && i > 0 && kinds[i - 1] == SpanKind.DATE
        val x = time(i + at, bare = at > 0 || afterDate) ?: return false
        if (afterDate && !x.explicit && x.time.hour !in 1..12) return false
        // "at 3 people", "10 times": a number that is a count, not a time.
        if (!x.explicit && free(i + at + 1) && t[i + at + 1].k !in p.parts && (p.units.containsKey(t[i + at + 1].k) || t[i + at + 1].k in timesWords)) return false
        // "pendant 2 heures": a length, though "heures" also says o'clock.
        if (at == 0 && i > 0 && !used[i - 1] && t[i - 1].k in p.forWord && free(i + 1) && p.units.containsKey(t[i + 1].k)) return false
        if (afterDate && !x.explicit) {
            val sep = phrase(i + x.len, p.to)
            val y = if (sep > 0) time(i + x.len + sep, bare = true) else null
            if (y != null) {
                // "Dinner Fri 6-8", "tonight 10-12": two hours after the day are when it runs, up to 12 hours
                // long; "Sat 3-1", which would run 22, is a score.
                val s = guess(x)
                val ends = if (y.meridiem) listOf(y.time) else listOf(guess(y), y.time.plusHours(12))
                val e = ends.firstOrNull { Math2.floorMod(Duration.between(s, it).toMinutes(), 1440L) in 1..720 } ?: return false
                time = s; endTime = e; endFixed = y.meridiem
                if (tonight && s.hour < 5) late = true
                mark(i, x.len + sep + y.len, SpanKind.TIME)
                partAfter(i + x.len + sep + y.len)
                return true
            }
        }
        time = guess(x)
        if (tonight && time!!.hour < 5) late = true
        mark(i, at + x.len, SpanKind.TIME)
        partAfter(i + at + x.len)
        return true
    }

    /** "in the morning" or "evening" right after a time or a day. */
    fun partAfter(i: Int): Boolean {
        var j = i
        j += phrase(j, p.inWord)
        // "a las 5 de la tarde", "mañana por la mañana", "à 8h du soir".
        if (j == i && free(j) && t[j].k in setOf("de", "du", "por")) j++
        if (free(j) && t[j].k in setOf("the", "der", "la", "le")) j++
        val h = if (free(j)) p.parts[t[j].k] else null
        if (h == null) return false
        if (h >= 13) {
            evening = true
            toEvening()
        }
        // Only a default: "tomorrow evening at 6" still says 6.
        if (time == null) partTime = LocalTime.of(h, 0)
        mark(i, j - i + 1, SpanKind.TIME)
        return true
    }

    /**
     * A morning start moved to the evening, the end along with it: "tonight from 8 to 10" is 20 to 22,
     * "tonight 11-1" 23 to 1. When no end keeps the event to 12 hours or less, as for "9 bis 17 Uhr
     * abends", the words disagree and both stay as they were said.
     */
    fun toEvening() {
        val s = time ?: return
        if (s.hour !in 1..11) return
        val start = s.plusHours(12)
        val e = endTime ?: run { time = start; return }
        val ends = if (endFixed) listOf(e) else listOfNotNull(e.takeIf { it.hour < 12 }?.plusHours(12), e, e.takeIf { it.hour > 12 }?.minusHours(12))
        ends.firstOrNull { val m = Math2.floorMod(Duration.between(start, it).toMinutes(), 1440L); m in 1..720 }?.let { time = start; endTime = it }
    }

    fun durationAt(i: Int): Boolean {
        val f = phrase(i, p.forWord)
        val c = compact(i + f)
        if (c != null && c.second in setOf(Unit.MINUTE, Unit.HOUR)) {
            duration = Duration.ofMinutes(minutes(c.first, c.second)); mark(i, f + 1, SpanKind.DURATION); return true
        }
        if (f == 0) return false
        var j = i + f
        // "half an hour", and "eine halbe Stunde" with the article first.
        val lead = phrase(j, p.an)
        val half = phrase(j + lead, p.half)
        if (half > 0) {
            j += lead + half
            j += phrase(j, p.an)
            if (free(j) && p.units[t[j].k] == Unit.HOUR) { duration = Duration.ofMinutes(30); mark(i, j - i + 1, SpanKind.DURATION); return true }
            return false
        }
        val num = number(j) ?: return false
        val unit = if (free(j + 1)) p.units[t[j + 1].k] else null
        if (unit != Unit.MINUTE && unit != Unit.HOUR && unit != Unit.DAY) return false
        var len = j - i + 2
        var mins = minutes(num, unit)
        // "for an hour and a half"
        if (unit == Unit.HOUR && phrase(i + len, p.and) > 0 && phrase(i + len + 1, p.an) > 0 && phrase(i + len + 2, p.half) > 0) { mins += 30; len += 3 }
        if (unit == Unit.DAY) { endDate = null; allDay = true }
        duration = Duration.ofMinutes(mins)
        mark(i, len, SpanKind.DURATION)
        return true
    }

    /** "in 20 minutes", "in an hour": a time from now. */
    fun fromNowAt(i: Int): Boolean {
        val inn = phrase(i, p.inWord)
        if (inn == 0) return false
        val c = compact(i + inn)
        val num = c?.first ?: number(i + inn) ?: return false
        val unit = c?.second ?: if (free(i + inn + 1)) p.units[t[i + inn + 1].k] else null
        if (unit != Unit.MINUTE && unit != Unit.HOUR) return false
        val at = now.plusMinutes(minutes(num, unit)).withSecond(0).withNano(0)
        date = at.toLocalDate(); time = at.toLocalTime()
        mark(i, inn + if (c != null) 1 else 2, SpanKind.TIME)
        return true
    }

    fun dateRuleAt(i: Int): Boolean {
        val on = phrase(i, p.on)
        val d = dateAt(i + on) ?: return dayRangeAt(i, on)
        // A later date is no new start for a range already read either: "5-8 Dec at 4 until Dec 20".
        if (date != null && on == 0) return false
        // A new start leaves the old range behind: its end could be before the new start.
        endDate = null
        date = d.date
        d.alt?.let { alternatives += it }
        if (d.evening) { evening = true; tonight = true }
        mark(i, on + d.len, SpanKind.DATE)
        // "Dec 5 to Dec 8"
        val after = i + on + d.len
        val sep = phrase(after, p.to)
        if (sep > 0) {
            val x = after + sep
            // "Mon-Wed" on a Tuesday: the Wednesday after that Monday, not tomorrow.
            val e = dateAt(x)?.let { e -> weekday(x)?.takeIf { e.len == 1 && e.date.isBefore(d.date) }?.let { e.copy(date = upcoming(it, d.date)) } ?: e }
            if (e != null) {
                if (!e.date.isBefore(d.date)) { endDate = e.date; mark(after, sep + e.len, SpanKind.DATE) }
            } else if ((p.months.containsKey(k(i + on)) || ordinal.matches(k(i + on))) && k(after) !in p.at) {
                // Not "le 5 décembre à 9": "à" is "to" and "at" both, and before a bare number it is the hour.
                // "Dec 5-8": a bare day after a day of a month ends in that month, unless it is an hour.
                dayNum(x)?.takeIf { !free(x + 1) || t[x + 1].k !in p.am + p.pm + p.hourWord + p.units.keys }?.let { n ->
                    runCatching { d.date.withDayOfMonth(n) }.getOrNull()?.takeIf { it.isAfter(d.date) }?.let { endDate = it; mark(after, sep + 1, SpanKind.DATE) }
                }
            }
        }
        partAfter(after)
        return true
    }

    /** "5-8 Dec", "du 5 au 8 décembre", "vom 5. bis 8. Dezember": the first day takes the second's month. */
    fun dayRangeAt(i: Int, on: Int): Boolean {
        val j = i + on
        val first = dayNum(j) ?: return false
        if (date != null && on == 0) return false
        val sep = phrase(j + 1, p.to)
        if (sep == 0 || dayNum(j + 1 + sep) == null) return false
        val e = dateAt(j + 1 + sep) ?: return false
        val start = runCatching { e.date.withDayOfMonth(first) }.getOrNull()?.takeIf { it.isBefore(e.date) }
            ?: runCatching { e.date.minusMonths(1).withDayOfMonth(first) }.getOrNull()?.takeIf { it.day > e.date.day }
            ?: return false
        date = start
        endDate = e.date
        mark(i, on + 1 + sep + e.len, SpanKind.DATE)
        partAfter(j + 1 + sep + e.len)
        return true
    }

    fun locationAt(i: Int): Boolean {
        val at = phrase(i, p.at).takeIf { it > 0 } ?: if (k(i) in p.inWord && free(i)) 1 else 0
        if (at == 0) return false
        val j = i + at
        if (!free(j)) return false
        val isAt = t[i].k == "@"
        if (!isAt && !t[j].isCap) return false
        if (time(j, bare = true) != null || dateAt(j) != null || p.months.containsKey(t[j].k)) return false
        var e = j
        while (free(e) && (e == j || t[e].isCap || t[e].k in setOf("&", "'s", "de", "del", "la", "of", "the") && free(e + 1) && t[e + 1].isCap) && dateAt(e) == null && weekday(e) == null) e++
        if (e == j) return false
        location = text.substring(t[j].start, t[e - 1].end)
        mark(i, e - i, SpanKind.LOCATION)
        return true
    }

    fun go(): Parsed {
        // Each rule claims its words in turn over the whole text, most specific first.
        val passes: List<(Int) -> Boolean> = listOf(::reminderAt, ::allDayAt, ::repeatAt, ::fromNowAt, ::rangeAt, ::dateRuleAt, ::timeAt, ::durationAt)
        for (rule in passes) {
            var i = 0
            while (i < n) { if (free(i)) rule(i); i++ }
        }
        // A part of the day standing alone after the date words: "tomorrow morning".
        if (time == null && partTime == null) for (i in 0 until n) if (free(i) && i > 0 && used[i - 1]) partAfter(i)
        if (time == null) time = partTime
        if (evening && !late) toEvening()
        if (date != null && time == null && evening) time = LocalTime.of(20, 0)
        // Tonight's small hours are the next day's, unless they are still ahead of a clock that is already past midnight.
        if (late) date?.let { d -> if (!d.atTime(time!!).isAfter(now)) date = d.plusDays(1) }
        for (i in 0 until n) if (free(i)) locationAt(i)

        // A weekly rule with no date starts on its first day.
        if (date == null && byDay.isNotEmpty()) date = byDay.map { upcoming(it) }.min()
        if (time != null && endTime == null && duration != null && allDay) allDay = false
        if (duration != null && duration!!.toMinutes() % 1440 == 0L && time == null && duration!!.toDays() > 0) { allDay = true; endDate = (date ?: today).plusDays(duration!!.toDays() - 1) }
        if (allDay) { time = null; endTime = null }

        val rule = freq?.let {
            RecurrenceRule(it, interval, count = count, until = until?.let { u -> Until.OnDate(u) }, byDay = if (it == Freq.WEEKLY) byDay.map { d -> WeekdayNum(0, d) } else emptyList())
        }
        return Parsed(title(), date, time, endDate, endTime, duration, allDay || (date != null && time == null), rule, reminders.distinct().sortedDescending(), location, spans.sortedBy { it.start }, alternatives, p.code)
    }

    fun title(): String {
        val sb = StringBuilder()
        var last = -1
        val keep = (0 until n).filter { !used[it] }.toMutableList()
        // Glue left at either end ("on", "at", "from") was part of a date or time.
        while (keep.isNotEmpty() && t[keep.first()].k in p.glue) keep.removeAt(0)
        while (keep.isNotEmpty() && t[keep.last()].k in p.glue) keep.removeAt(keep.size - 1)
        // Glue left right next to a claimed span, inside the text, too: "Lunch on [Friday] with Sam".
        keep.removeAll { i -> t[i].k in p.glue && t[i].k !in setOf("and", "&", "und", "y", "et", "the", "me") && (i + 1 < n && used[i + 1]) && (i == 0 || !used[i - 1]) && t[i].k !in setOf(",") }
        for (i in keep) {
            if (last >= 0) {
                val gap = text.substring(t[last].end, t[i].start)
                sb.append(if (i == last + 1 && gap.isBlank()) gap.ifEmpty { "" }.let { if (it.isEmpty()) "" else " " } else " ")
            }
            sb.append(t[i].text)
            last = i
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim().trim(',', '-', '–').trim()
    }
}

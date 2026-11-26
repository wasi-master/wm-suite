package com.wasimaster.wmsuite.calendar

import com.wasimaster.wmsuite.time.monthLength
import com.wasimaster.wmsuite.time.plusDays
import kotlinx.datetime.DateTimeArithmeticException
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** RRULE text to [RecurrenceRule] and back. */
object RRuleCodec {

    private val DAY_CODES = mapOf(
        "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY,
        "TH" to DayOfWeek.THURSDAY, "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
    )
    private val CODE_OF = DAY_CODES.entries.associate { (k, v) -> v to k }
    private val BYDAY = Regex("""([+-]?[0-9]{1,2})?(MO|TU|WE|TH|FR|SA|SU)""")

    /** The code RFC 5545 writes a weekday as. */
    fun code(day: DayOfWeek): String = CODE_OF.getValue(day)

    /** The weekday a two-letter code names, or null. */
    fun dayOf(code: String): DayOfWeek? = DAY_CODES[code.uppercase()]

    /** [text], with or without its `RRULE:` prefix; null when it is not a rule this can read. */
    fun parseOrNull(text: String?): RecurrenceRule? = text?.let { runCatching { parse(it) }.getOrNull() }

    /** [text] as a rule. Throws [IllegalArgumentException] for anything RFC 5545 does not allow. */
    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun parse(text: String): RecurrenceRule {
        val body = text.trim().let { if (it.startsWith("RRULE:", ignoreCase = true)) it.substring(6) else it }.trim()
        require(body.isNotEmpty()) { "Empty rule" }
        var freq: Freq? = null
        var interval = 1
        var count: Int? = null
        var until: Until? = null
        var bySecond = emptyList<Int>()
        var byMinute = emptyList<Int>()
        var byHour = emptyList<Int>()
        var byDay = emptyList<WeekdayNum>()
        var byMonthDay = emptyList<Int>()
        var byYearDay = emptyList<Int>()
        var byWeekNo = emptyList<Int>()
        var byMonth = emptyList<Int>()
        var bySetPos = emptyList<Int>()
        var wkst: DayOfWeek? = null
        var rscale: String? = null
        var skip: String? = null
        val extras = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>()
        for (raw in body.split(';')) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            require(eq > 0) { "Rule part without a value: $part" }
            val key = part.substring(0, eq).trim().uppercase()
            val value = part.substring(eq + 1).trim()
            require(seen.add(key)) { "$key appears twice" }
            when (key) {
                "FREQ" -> freq = runCatching { Freq.valueOf(value.uppercase()) }.getOrNull()
                    ?: throw IllegalArgumentException("Unknown FREQ: $value")
                "INTERVAL" -> interval = value.toIntStrict()
                "COUNT" -> count = value.toIntStrict()
                "UNTIL" -> until = parseUntil(value)
                "BYSECOND" -> bySecond = value.ints()
                "BYMINUTE" -> byMinute = value.ints()
                "BYHOUR" -> byHour = value.ints()
                "BYDAY" -> byDay = value.split(',').map { parseWeekday(it.trim()) }
                "BYMONTHDAY" -> byMonthDay = value.ints()
                "BYYEARDAY" -> byYearDay = value.ints()
                "BYWEEKNO" -> byWeekNo = value.ints()
                // RFC 7529 lets a month carry an L for a leap month; this model keeps only
                // Gregorian months, so such a rule is read but its leap months fall to extras.
                "BYMONTH" -> if (value.contains('L', ignoreCase = true)) extras += key to value else byMonth = value.ints()
                "BYSETPOS" -> bySetPos = value.ints()
                "WKST" -> wkst = dayOf(value) ?: throw IllegalArgumentException("Unknown WKST: $value")
                "RSCALE" -> rscale = value
                "SKIP" -> skip = value
                else -> extras += key to value
            }
        }
        return RecurrenceRule(
            freq = freq ?: throw IllegalArgumentException("No FREQ"),
            interval = interval,
            count = count,
            until = until,
            bySecond = bySecond,
            byMinute = byMinute,
            byHour = byHour,
            byDay = byDay,
            byMonthDay = byMonthDay,
            byYearDay = byYearDay,
            byWeekNo = byWeekNo,
            byMonth = byMonth,
            bySetPos = bySetPos,
            wkst = wkst,
            rscale = rscale,
            skip = skip,
            extras = extras,
        )
    }

    /** [rule] as RRULE text, without the `RRULE:` prefix. */
    fun format(rule: RecurrenceRule): String = buildList {
        rule.rscale?.let { add("RSCALE=$it") }
        add("FREQ=${rule.freq.name}")
        rule.until?.let { add("UNTIL=" + formatUntil(it)) }
        rule.count?.let { add("COUNT=$it") }
        if (rule.interval != 1) add("INTERVAL=${rule.interval}")
        if (rule.bySecond.isNotEmpty()) add("BYSECOND=" + rule.bySecond.joinToString(","))
        if (rule.byMinute.isNotEmpty()) add("BYMINUTE=" + rule.byMinute.joinToString(","))
        if (rule.byHour.isNotEmpty()) add("BYHOUR=" + rule.byHour.joinToString(","))
        if (rule.byDay.isNotEmpty()) add("BYDAY=" + rule.byDay.joinToString(",") { formatWeekday(it) })
        if (rule.byMonthDay.isNotEmpty()) add("BYMONTHDAY=" + rule.byMonthDay.joinToString(","))
        if (rule.byYearDay.isNotEmpty()) add("BYYEARDAY=" + rule.byYearDay.joinToString(","))
        if (rule.byWeekNo.isNotEmpty()) add("BYWEEKNO=" + rule.byWeekNo.joinToString(","))
        if (rule.byMonth.isNotEmpty()) add("BYMONTH=" + rule.byMonth.joinToString(","))
        if (rule.bySetPos.isNotEmpty()) add("BYSETPOS=" + rule.bySetPos.joinToString(","))
        rule.wkst?.let { add("WKST=" + code(it)) }
        rule.skip?.let { add("SKIP=$it") }
        rule.extras.forEach { (k, v) -> add("$k=$v") }
    }.joinToString(";")

    fun formatWeekday(w: WeekdayNum): String = (if (w.ordinal == 0) "" else w.ordinal.toString()) + code(w.day)

    fun parseWeekday(text: String): WeekdayNum {
        val m = BYDAY.matchEntire(text.uppercase()) ?: throw IllegalArgumentException("Bad BYDAY entry: $text")
        val ordinal = m.groupValues[1].takeIf { it.isNotEmpty() }?.removePrefix("+")?.toInt() ?: 0
        require(m.groupValues[1].isEmpty() || ordinal != 0) { "BYDAY ordinal cannot be 0" }
        return WeekdayNum(ordinal, DAY_CODES.getValue(m.groupValues[2]))
    }

    fun parseUntil(value: String): Until {
        val v = value.trim().uppercase()
        // A bad date is a bad rule: the same IllegalArgumentException as every other part.
        val until = try {
            when {
                v.length == 8 -> readDate(v)?.let { Until.OnDate(it) }
                v.endsWith("Z") -> readDateTime(v.dropLast(1))?.let { Until.AtInstant(it.toInstant(TimeZone.UTC)) }
                else -> readDateTime(v)?.let { Until.Floating(it) }
            }
        } catch (e: IllegalArgumentException) {
            // A year past what this platform's dates hold.
            throw IllegalArgumentException("Bad UNTIL: $value", e)
        } catch (e: DateTimeArithmeticException) {
            // 24:00:00 on the last day there is.
            throw IllegalArgumentException("Bad UNTIL: $value", e)
        }
        return until ?: throw IllegalArgumentException("Bad UNTIL: $value")
    }

    fun formatUntil(until: Until): String = when (until) {
        is Until.OnDate -> formatDate(until.date)
        is Until.Floating -> formatDateTime(until.dateTime)
        is Until.AtInstant -> formatDateTime(until.instant.toLocalDateTime(TimeZone.UTC)) + "Z"
    }

    /*
     * yyyyMMdd and yyyyMMdd'T'HHmmss read and written the way java.time's DateTimeFormatter did
     * with its default (smart) resolver, so rules read and write as they always have: the year is
     * four digits, or a + and more than four; a day the month does not have but no month has more
     * than (the 30th of February) is the month's last day; 24:00:00 is midnight the day after; and
     * a year of 0 or less is written as its year of the era, as yyyy prints it.
     */

    private fun readDate(s: String): LocalDate? {
        if (s.length < 8) return null
        val yearText = s.substring(0, s.length - 4)
        val year = when {
            yearText.length == 4 -> digits(yearText)
            yearText.length > 5 && yearText[0] == '+' -> digits(yearText.substring(1))
            else -> null
        } ?: return null
        val month = digits(s.substring(s.length - 4, s.length - 2)) ?: return null
        val day = digits(s.substring(s.length - 2)) ?: return null
        if (year < 1 || month !in 1..12 || day !in 1..31) return null
        return LocalDate(year, month, minOf(day, monthLength(year, month)))
    }

    private fun readDateTime(s: String): LocalDateTime? {
        val t = s.length - 7
        if (t < 8 || s[t] != 'T') return null
        val date = readDate(s.substring(0, t)) ?: return null
        val hour = digits(s.substring(t + 1, t + 3)) ?: return null
        val minute = digits(s.substring(t + 3, t + 5)) ?: return null
        val second = digits(s.substring(t + 5)) ?: return null
        if (hour == 24 && minute == 0 && second == 0) return LocalDateTime(date.plusDays(1), LocalTime(0, 0))
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return LocalDateTime(date, LocalTime(hour, minute, second))
    }

    /** ASCII digits only, as the formatter took them; null for anything else or a number past an Int. */
    private fun digits(s: String): Int? = if (s.isNotEmpty() && s.all { it in '0'..'9' }) s.toIntOrNull() else null

    private fun formatDate(d: LocalDate): String {
        val yearOfEra = if (d.year <= 0) 1L - d.year else d.year.toLong()
        val year = yearOfEra.toString().padStart(4, '0').let { if (yearOfEra > 9999) "+$it" else it }
        return year + two(d.month.number) + two(d.day)
    }

    private fun formatDateTime(t: LocalDateTime): String = formatDate(t.date) + "T" + two(t.hour) + two(t.minute) + two(t.second)

    private fun two(n: Int): String = n.toString().padStart(2, '0')

    private fun String.toIntStrict(): Int = trim().removePrefix("+").toIntOrNull() ?: throw IllegalArgumentException("Not a number: $this")

    private fun String.ints(): List<Int> = split(',').map { it.toIntStrict() }
}

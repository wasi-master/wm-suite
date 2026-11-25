package com.wasimaster.wmsuite.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** RRULE text to [RecurrenceRule] and back. */
object RRuleCodec {

    private val DAY_CODES = mapOf(
        "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY,
        "TH" to DayOfWeek.THURSDAY, "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
    )
    private val CODE_OF = DAY_CODES.entries.associate { (k, v) -> v to k }
    private val BYDAY = Regex("""([+-]?\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)""")
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)

    /** The code RFC 5545 writes a weekday as. */
    fun code(day: DayOfWeek): String = CODE_OF.getValue(day)

    /** The weekday a two-letter code names, or null. */
    fun dayOf(code: String): DayOfWeek? = DAY_CODES[code.uppercase(Locale.ROOT)]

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
            val key = part.substring(0, eq).trim().uppercase(Locale.ROOT)
            val value = part.substring(eq + 1).trim()
            require(seen.add(key)) { "$key appears twice" }
            when (key) {
                "FREQ" -> freq = runCatching { Freq.valueOf(value.uppercase(Locale.ROOT)) }.getOrNull()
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
        val m = BYDAY.matchEntire(text.uppercase(Locale.ROOT)) ?: throw IllegalArgumentException("Bad BYDAY entry: $text")
        val ordinal = m.groupValues[1].takeIf { it.isNotEmpty() }?.removePrefix("+")?.toInt() ?: 0
        require(m.groupValues[1].isEmpty() || ordinal != 0) { "BYDAY ordinal cannot be 0" }
        return WeekdayNum(ordinal, DAY_CODES.getValue(m.groupValues[2]))
    }

    fun parseUntil(value: String): Until {
        val v = value.trim().uppercase(Locale.ROOT)
        // A bad date is a bad rule: the same IllegalArgumentException as every other part.
        return try {
            when {
                v.length == 8 -> Until.OnDate(LocalDate.parse(v, DATE))
                v.endsWith("Z") -> Until.AtInstant(LocalDateTime.parse(v.dropLast(1), DATE_TIME).toInstant(ZoneOffset.UTC))
                else -> Until.Floating(LocalDateTime.parse(v, DATE_TIME))
            }
        } catch (e: DateTimeException) {
            throw IllegalArgumentException("Bad UNTIL: $value", e)
        }
    }

    fun formatUntil(until: Until): String = when (until) {
        is Until.OnDate -> DATE.format(until.date)
        is Until.Floating -> DATE_TIME.format(until.dateTime)
        is Until.AtInstant -> DATE_TIME.format(LocalDateTime.ofInstant(until.instant, ZoneOffset.UTC)) + "Z"
    }

    private fun String.toIntStrict(): Int = trim().removePrefix("+").toIntOrNull() ?: throw IllegalArgumentException("Not a number: $this")

    private fun String.ints(): List<Int> = split(',').map { it.toIntStrict() }
}

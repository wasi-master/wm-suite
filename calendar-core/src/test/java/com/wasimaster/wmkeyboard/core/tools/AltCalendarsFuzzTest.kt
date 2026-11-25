package com.wasimaster.wmkeyboard.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer
import java.time.LocalDate
import java.time.chrono.JapaneseDate
import java.time.temporal.ChronoField

/** Every day over three centuries through every calendar: no throw, days that follow on, and known dates. */
class AltCalendarsFuzzTest {

    private fun days(from: LocalDate, to: LocalDate): Sequence<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }

    private fun jdn(d: LocalDate) = CalendarSystems.gregorianToJdn(d.year, d.monthValue, d.dayOfMonth)

    private fun date(y: Int, m: Int, d: Int) = CalendarSystems.SimpleDate(y, m, d)

    @Test fun gregorianJdnMatchesJavaTime() {
        for (d in days(LocalDate.of(1600, 1, 1), LocalDate.of(2400, 12, 31))) {
            val j = jdn(d)
            assertEquals(d.toString(), d.toEpochDay() + 2440588, j)
            assertEquals(d.toString(), date(d.year, d.monthValue, d.dayOfMonth), CalendarSystems.jdnToGregorian(j))
            assertEquals(d.toString(), d.dayOfWeek.value % 7, CalendarSystems.dayOfWeek(j))
        }
    }

    @Test fun everyCalendarEveryDayLabelsWithoutThrowing() {
        for (d in days(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))) {
            for (cal in AltCalendar.entries) {
                if (cal == AltCalendar.CHINESE && d.year > 2100) continue
                for (adjust in if (cal == AltCalendar.HIJRI) listOf(-2, 0, 2) else listOf(0)) {
                    try {
                        AltCalendars.dayLabel(cal, d.year, d.monthValue, d.dayOfMonth, adjust)
                        AltCalendars.fullDate(cal, d.year, d.monthValue, d.dayOfMonth, adjust)
                        if (d.dayOfMonth == 1) AltCalendars.monthSpan(cal, d.year, d.monthValue, adjust)
                    } catch (e: Exception) {
                        throw AssertionError("$cal on $d (adjust $adjust) threw $e", e)
                    }
                }
            }
        }
    }

    /** Day after day, a calendar either counts on or starts a month at 1, and a finished month has a legal length. */
    private fun checkSuccession(name: String, from: LocalDate, to: LocalDate, lengths: IntRange, convert: (LocalDate) -> CalendarSystems.SimpleDate) {
        var prev = convert(from)
        var first = true
        for (d in days(from.plusDays(1), to)) {
            val cur = convert(d)
            val ok = if (cur.day == 1) {
                (cur.month != prev.month || cur.year != prev.year) && (first || prev.day in lengths)
            } else {
                cur.day == prev.day + 1 && cur.month == prev.month && cur.year == prev.year
            }
            assertTrue("$name: $prev then $cur on $d", ok)
            if (cur.day == 1) first = false
            prev = cur
        }
    }

    @Test fun hebrewDaysFollowOnAndYearsHaveLegalLengths() {
        checkSuccession("hebrew", LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31), 29..30) { AltCalendars.hebrew(it.year, it.monthValue, it.dayOfMonth) }
        for (y in 5660..5960) {
            val len = AltCalendars.hebrewNewYear(y + 1) - AltCalendars.hebrewNewYear(y)
            assertTrue("$y has $len days", len in setOf(353L, 354L, 355L, 383L, 384L, 385L))
            assertEquals("$y length vs leap", AltCalendars.isHebrewLeap(y), len > 360)
            // Rosh Hashanah never falls on a Sunday, Wednesday or Friday.
            assertTrue("$y new year weekday", CalendarSystems.dayOfWeek(AltCalendars.hebrewNewYear(y)) !in setOf(0, 3, 5))
        }
    }

    @Test fun hebrewKnownDates() {
        assertEquals(date(5785, 1, 1), AltCalendars.hebrew(2024, 10, 3))
        assertEquals(date(5786, 1, 1), AltCalendars.hebrew(2025, 9, 23))
        assertEquals(date(5787, 1, 1), AltCalendars.hebrew(2026, 9, 12))
        assertEquals(date(5784, 1, 1), AltCalendars.hebrew(2023, 9, 16))
        assertEquals(date(5785, 1, 10), AltCalendars.hebrew(2024, 10, 12))
        // 15 Nisan 5785, Passover; 5785 is not a leap year, so Nisan is the 7th month from Tishrei.
        assertEquals(date(5785, 7, 15), AltCalendars.hebrew(2025, 4, 13))
        assertEquals("Nisan", AltCalendars.hebrewMonthName(5785, 7))
    }

    @Test fun persianRoundTripsAndMonthLengths() {
        checkSuccession("persian", LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31), 29..31) { AltCalendars.persian(it.year, it.monthValue, it.dayOfMonth) }
        for (d in days(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))) {
            val p = AltCalendars.persian(d.year, d.monthValue, d.dayOfMonth)
            assertEquals("$d -> $p", jdn(d), AltCalendars.persianToJdn(p.year, p.month, p.day))
            assertTrue("$d -> $p", p.day in 1..(if (p.month <= 6) 31 else 30))
        }
        assertEquals(date(1403, 1, 1), AltCalendars.persian(2024, 3, 20))
        assertEquals(date(1404, 1, 1), AltCalendars.persian(2025, 3, 21))
        assertEquals(date(1402, 1, 1), AltCalendars.persian(2023, 3, 21))
        assertEquals(date(1399, 1, 1), AltCalendars.persian(2020, 3, 20))
        assertEquals(date(1402, 12, 29), AltCalendars.persian(2024, 3, 19))
        assertEquals(date(1403, 12, 30), AltCalendars.persian(2025, 3, 20))
    }

    /** The civil tabular Hijri calendar from its definition: 354 days a year plus leap days, epoch 16 July 622 (Julian). */
    private fun tabularHijriToJdn(y: Int, m: Int, d: Int): Long =
        d + Math.ceil(29.5 * (m - 1)).toLong() + (y - 1) * 354L + Math.floorDiv(3 + 11 * y, 30) + 1948439L

    @Test fun hijriMatchesTheTabularDefinition() {
        checkSuccession("hijri", LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31), 29..30) { CalendarSystems.toHijri(it.year, it.monthValue, it.dayOfMonth) }
        for (d in days(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))) {
            val h = CalendarSystems.toHijri(d.year, d.monthValue, d.dayOfMonth)
            assertEquals("$d -> $h", jdn(d), tabularHijriToJdn(h.year, h.month, h.day))
        }
    }

    @Test fun sakaAndBengaliKnownDates() {
        checkSuccession("saka", LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31), 30..31) { AltCalendars.saka(it.year, it.monthValue, it.dayOfMonth) }
        assertEquals(date(1946, 1, 1), AltCalendars.saka(2024, 3, 21))
        assertEquals(date(1947, 1, 1), AltCalendars.saka(2025, 3, 22))
        assertEquals(date(1946, 12, 30), AltCalendars.saka(2025, 3, 21))
        checkSuccession("bengali", LocalDate.of(2019, 4, 14), LocalDate.of(2200, 12, 31), 29..31) { CalendarSystems.toBengali(it.year, it.monthValue, it.dayOfMonth) }
        assertEquals(date(1433, 1, 1), CalendarSystems.toBengali(2026, 4, 14))
        assertEquals(date(1432, 12, 30), CalendarSystems.toBengali(2026, 4, 13))
        // The revised calendar keeps these fixed: 21 February is 8 Falgun, 16 December is 1 Poush, 26 March is 12 Choitro.
        for (y in 2020..2040) {
            assertEquals(date(y - 594, 11, 8), CalendarSystems.toBengali(y, 2, 21))
            assertEquals(date(y - 593, 9, 1), CalendarSystems.toBengali(y, 12, 16))
            assertEquals(date(y - 594, 12, 12), CalendarSystems.toBengali(y, 3, 26))
        }
    }

    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    @Test fun japaneseErasMatchJavaTime() {
        for (d in days(LocalDate.of(1873, 1, 1), LocalDate.of(2200, 12, 31))) {
            val mine = AltCalendars.japaneseEra(d.year, d.monthValue, d.dayOfMonth)
            val theirs = JapaneseDate.from(d)
            assertEquals(d.toString(), theirs.get(ChronoField.YEAR_OF_ERA), mine.year)
            assertEquals(d.toString(), plain(theirs.era.toString()), plain(mine.romaji))
        }
    }

    private fun chinese(text: String) = LocalDate.parse(text).let { AltCalendars.chinese(it.year, it.monthValue, it.dayOfMonth) }

    @Test fun chineseNewYearsLeapMonthsAndFestivals() {
        for (text in listOf(
            "1985-02-20", "1990-01-27", "1995-01-31", "2000-02-05", "2001-01-24", "2004-01-22", "2005-02-09", "2006-01-29", "2007-02-18",
            "2008-02-07", "2009-01-26", "2010-02-14", "2011-02-03", "2012-01-23", "2013-02-10", "2014-01-31", "2015-02-19", "2016-02-08",
            "2017-01-28", "2018-02-16", "2019-02-05", "2020-01-25", "2021-02-12", "2022-02-01", "2023-01-22", "2024-02-10", "2025-01-29",
            "2026-02-17", "2027-02-06", "2028-01-26", "2029-02-13", "2030-02-03", "2031-01-23", "2032-02-11", "2033-01-31", "2034-02-19",
        )) {
            val c = chinese(text)
            assertEquals(text, listOf(LocalDate.parse(text).year, 1, 1, 0), listOf(c.year, c.month, c.day, if (c.leapMonth) 1 else 0))
            val eve = chinese(LocalDate.parse(text).minusDays(1).toString())
            assertEquals("$text eve", listOf(LocalDate.parse(text).year - 1, 12), listOf(eve.year, eve.month))
        }
        for ((text, month) in listOf(
            "2001-05-23" to 4, "2004-03-21" to 2, "2006-08-24" to 7, "2009-06-23" to 5, "2012-05-21" to 4, "2014-10-24" to 9,
            "2017-07-23" to 6, "2020-05-23" to 4, "2023-03-22" to 2, "2025-07-25" to 6, "2033-12-22" to 11,
        )) {
            val c = chinese(text)
            assertEquals(text, listOf(month, 1, 1), listOf(c.month, c.day, if (c.leapMonth) 1 else 0))
        }
        for (text in listOf("2023-09-29", "2024-09-17", "2025-10-06", "2026-09-25")) {
            val c = chinese(text)
            assertEquals("$text mid-autumn", listOf(8, 15, 0), listOf(c.month, c.day, if (c.leapMonth) 1 else 0))
        }
    }

    @Test fun chineseDaysFollowOn() {
        fun show(c: AltCalendars.ChineseDate) = "${c.year}-${c.month}${if (c.leapMonth) "L" else ""}-${c.day}"
        var prev = chinese("1901-01-01")
        for (d in days(LocalDate.of(1901, 1, 2), LocalDate.of(2100, 12, 31))) {
            val cur = AltCalendars.chinese(d.year, d.monthValue, d.dayOfMonth)
            val ok = if (cur.day == 1) {
                prev.day in 29..30 &&
                    (if (cur.leapMonth) cur.month == prev.month && !prev.leapMonth else cur.month == prev.month % 12 + 1) &&
                    (if (cur.month == 1 && !cur.leapMonth) cur.year == prev.year + 1 else cur.year == prev.year)
            } else {
                cur.day == prev.day + 1 && cur.month == prev.month && cur.leapMonth == prev.leapMonth && cur.year == prev.year
            }
            assertTrue("${show(prev)} then ${show(cur)} on $d", ok)
            prev = cur
        }
    }

    /** Found by fuzzing: before about 593 CE the tabular steps went negative and indexed month 316 of 12. */
    @Test fun hijriBeforeTheEpochCountsBack() {
        checkSuccession("early hijri", LocalDate.of(1, 1, 1), LocalDate.of(700, 12, 31), 29..30) { CalendarSystems.toHijri(it.year, it.monthValue, it.dayOfMonth) }
        for (d in days(LocalDate.of(1, 1, 1), LocalDate.of(700, 12, 31))) {
            val h = CalendarSystems.toHijri(d.year, d.monthValue, d.dayOfMonth)
            assertEquals("$d -> $h", jdn(d), tabularHijriToJdn(h.year, h.month, h.day))
            AltCalendars.fullDate(AltCalendar.HIJRI, d.year, d.monthValue, d.dayOfMonth)
        }
        assertEquals(date(1, 1, 1), CalendarSystems.toHijri(622, 7, 19))
        assertEquals(date(0, 12, 29), CalendarSystems.toHijri(622, 7, 18))
    }

    /** Found by fuzzing: names cut at the first space made "Rabi' al-Awwal–Rabi' al-Thani" read as one month, "Rabi'". */
    @Test fun hijriHeaderNamesBothMonthsOfAPair() {
        assertEquals("Rabi' I–Rabi' II 1447", AltCalendars.monthSpan(AltCalendar.HIJRI, 2025, 9))
        assertEquals("Jumada I–Jumada II 1447", AltCalendars.monthSpan(AltCalendar.HIJRI, 2025, 11))
        assertEquals("Dhu al-Qi'dah–Dhu al-Hijjah 1447", AltCalendars.monthSpan(AltCalendar.HIJRI, 2026, 5))
        for (y in 2000..2100) for (m in 1..12) {
            val a = CalendarSystems.toHijri(y, m, 1)
            val b = CalendarSystems.toHijri(y, m, CalendarSystems.gregorianMonthLength(y, m))
            assertEquals("$y-$m", a.month == b.month, !AltCalendars.monthSpan(AltCalendar.HIJRI, y, m).contains('–'))
        }
    }
}

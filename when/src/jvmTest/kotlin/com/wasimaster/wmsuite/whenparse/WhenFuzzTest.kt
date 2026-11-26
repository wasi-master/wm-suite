package com.wasimaster.wmsuite.whenparse

import com.wasimaster.wmsuite.time.*
import com.wasimaster.wmsuite.calendar.RRuleCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import java.util.Random

/** Random and mutated lines: [When] must never throw or hang, and what it reads must hang together. */
class WhenFuzzTest {

    private val monday = LocalDateTime.of(2026, 11, 23, 10, 0)

    private val phrases = listOf(
        "lunch with Sam tomorrow at 1pm for 2 hours", "every other tuesday 9-10", "3/4 at noon", "next fri 23:59", "Movie 12am",
        "Movie 12pm", "party at midnight", "check oven in 90 minutes", "rent on the 31st", "Pay on the 30th", "Leap party Feb 29",
        "Trip from Dec 5 to Dec 8", "Standup every weekday at 9:15 until Dec 30", "Course every Tuesday for 6 weeks",
        "Interview Thursday 2pm remind me 30 minutes before", "Dinner tonight at 8", "Run tomorrow morning", "Release January 15 2027",
        "Gym every Monday and Thursday at 7am 10 times", "Coffee 10:30-11", "Board meeting in Conference Room B at 3pm",
        "Lunch @ Nando's on Wednesday at noon", "Deep work tomorrow 9am 2h", "Holiday in 2 weeks", "Party this weekend",
        "Zahnarzt morgen um 15 Uhr", "Cena el viernes a las 21:00", "Réunion après-demain de 10h à 11h", "Offsite next week all day",
        "Meeting 31/12/2026 at 23:30 for 90 min", "New year 1/1 at 0:00", "every year on Dec 31", "daily at 7 until tomorrow",
    )

    private val vocab = listOf(
        "at", "on", "in", "for", "from", "to", "until", "every", "other", "next", "this", "the", "and", "-", ",", "@", "remind", "me", "before",
        "0", "1", "2", "12", "13", "24", "25", "29", "30", "31", "32", "45th", "0th", "99th", "31st", "60", "90", "100", "2027", "1900", "2200",
        "99999999999", "2147483647", "2147483648", "4294967296", "999999999", "99999999999h", "2147483647m", "9999999d", "0h", "0m",
        "12am", "12pm", "0am", "0pm", "24:00", "23:59", "12:30am", "9.30", "7h30", "17h", "25h", "12:60", "noon", "midnight",
        "am", "pm", "a.m.", "p.m.", "o'clock", "times", "hours", "hour", "minutes", "min", "days", "weeks", "months", "years", "day", "week", "month", "year",
        "Monday", "mon", "tues", "thurs", "fridays", "sundays", "weekend", "weekdays", "today", "tomorrow", "tonight", "yesterday",
        "day after tomorrow", "Feb", "February", "Dec", "December", "29", "2/29", "29/2", "31/4", "2026-02-29", "2028-02-29", "13/13", "0/0",
        "morning", "evening", "night", "all day", "half", "an", "a", "of", "daily", "weekly", "monthly", "yearly", "fortnightly",
        "Sam", "Blue", "Bottle", "Café", "Ünïcødé", "日本", "🎉", "\u0000", "​", "İstanbul", "ß", "ﬁ", "'", "’", ".", "!", "?",
    )

    private fun mutate(r: Random, text: String): String {
        val words = text.split(' ').toMutableList()
        repeat(1 + r.nextInt(4)) {
            when (r.nextInt(5)) {
                0 -> words.add(r.nextInt(words.size + 1), vocab[r.nextInt(vocab.size)])
                1 -> if (words.size > 1) words.removeAt(r.nextInt(words.size))
                2 -> if (words.isNotEmpty()) words[r.nextInt(words.size)] = vocab[r.nextInt(vocab.size)]
                3 -> if (words.isNotEmpty()) words[r.nextInt(words.size)] = words[r.nextInt(words.size)].uppercase()
                else -> words.add(r.nextInt(words.size + 1), randomString(r, 1 + r.nextInt(6)))
            }
        }
        return words.joinToString(if (r.nextInt(8) == 0) "  " else " ")
    }

    private fun randomString(r: Random, len: Int): String = buildString {
        repeat(len) {
            append(
                when (r.nextInt(4)) {
                    0 -> "0123456789"[r.nextInt(10)]
                    1 -> "abcdefghijklmnopqrstuvwxyz"[r.nextInt(26)]
                    2 -> ":/.-–,@&'h "[r.nextInt(11)]
                    else -> r.nextInt(0x3000).toChar()
                },
            )
        }
    }

    private val nows = listOf(
        monday, LocalDateTime.of(2026, 11, 23, 23, 59), LocalDateTime.of(2026, 12, 31, 23, 30), LocalDateTime.of(2027, 2, 28, 12, 0),
        LocalDateTime.of(2028, 2, 29, 0, 0), LocalDateTime.of(2026, 1, 31, 8, 0), LocalDateTime.of(2026, 4, 30, 18, 0),
    )

    /** Everything that must hold whatever the text. */
    private fun check(text: String, now: LocalDateTime, lang: String): String? {
        val p = try {
            When.parse(text, now, lang, Options(dayFirst = text.length % 2 == 0))
        } catch (e: Throwable) {
            return "threw $e"
        }
        for (s in p.spans) if (s.start < 0 || s.end > text.length || s.start >= s.end) return "bad span $s"
        if (p.reminders.any { it < 0 }) return "negative reminder ${p.reminders}"
        if (p.duration?.isNegative() == true) return "negative duration ${p.duration}"
        val start = try { p.start(now) } catch (e: Throwable) { return "start threw $e" }
        val end = try { p.end(now, Duration.ofHours(1)) } catch (e: Throwable) { return "end threw $e" }
        if ((start == null) != (end == null)) return "start $start but end $end"
        if (start != null && end!! < start) return "end $end before start $start"
        if (p.endDate != null && p.date != null && p.endDate!! < p.date) return "end date ${p.endDate} before date ${p.date}"
        p.rule?.let { RRuleCodec.parse(RRuleCodec.format(it)) }
        return null
    }

    @Test fun mutatedPhrasesNeverBreak() {
        val r = Random(2026)
        val failures = LinkedHashMap<String, String>()
        val t0 = System.nanoTime()
        repeat(40_000) {
            val text = if (r.nextInt(10) == 0) randomString(r, r.nextInt(60)) else mutate(r, phrases[r.nextInt(phrases.size)])
            val now = nows[r.nextInt(nows.size)]
            val lang = listOf("en", "en", "de", "es", "fr")[r.nextInt(5)]
            check(text, now, lang)?.let { if (failures.size < 25) failures.putIfAbsent(it.substringBefore(' ') + it.substringAfter("threw ").substringBefore(':'), "[$lang] \"$text\" at $now: $it") }
        }
        assertTrue(failures.values.joinToString("\n"), failures.isEmpty())
        assertTrue("too slow", (System.nanoTime() - t0) / 1_000_000 < 60_000)
    }

    @Test fun longInputsStayQuick() {
        val times = ArrayList<String>()
        for (text in listOf("1".repeat(5000) + "a", "at ".repeat(3000), "every other ".repeat(1000), "Monday and ".repeat(1000), "Á".repeat(10_000),
            "Lunch with Sam tomorrow at 1pm for 2 hours ".repeat(100), "Meeting Room ".repeat(1000), "5 ".repeat(2000))) {
            val t0 = System.nanoTime()
            assertNull(text.take(20), check(text, monday, "en"))
            times += "${text.take(15)}: ${(System.nanoTime() - t0) / 1_000_000} ms"
        }
        assertTrue(times.joinToString("\n"), times.all { it.substringAfterLast(": ").removeSuffix(" ms").toLong() < 2_000 })
    }

    // ---- what particular phrases read as ----

    private fun parse(text: String, now: LocalDateTime = monday) = When.parse(text, now)

    @Test fun twelveOClocks() {
        assertEquals(LocalTime.MIDNIGHT, parse("Movie 12am").time)
        assertEquals(LocalTime.NOON, parse("Movie 12pm").time)
        assertEquals(LocalTime.of(0, 30), parse("Movie 12:30am").time)
        assertEquals(LocalTime.of(12, 30), parse("Movie 12:30pm").time)
        assertEquals(LocalTime.MIDNIGHT, parse("Movie at 12 am").time)
        assertEquals(LocalTime.MIDNIGHT, parse("Movie at midnight").time)
        assertEquals(LocalTime.of(23, 59), parse("Deadline next fri 23:59").time)
        assertEquals(LocalDate.of(2026, 12, 4), parse("Deadline next fri 23:59").date)
    }

    @Test fun tomorrowJustBeforeMidnight() {
        val late = LocalDateTime.of(2026, 11, 23, 23, 59)
        assertEquals(LocalDate.of(2026, 11, 24), parse("Gym tomorrow", late).date)
        assertEquals(LocalDateTime.of(2026, 11, 24, 1, 29), parse("Check in 90 minutes", late).start(late))
        // A time with no day that has already gone today is tomorrow's.
        assertEquals(LocalDateTime.of(2026, 11, 24, 9, 0), parse("Call at 9am", late).start(late))
    }

    @Test fun nextMondayFromAMonday() {
        assertEquals(LocalDate.of(2026, 11, 30), parse("Sync next Monday").date)
        assertEquals(LocalDate.of(2026, 11, 23), parse("Sync Monday").date)
        assertEquals(LocalDate.of(2026, 11, 23), parse("Sync this Monday").date)
    }

    @Test fun monthEnds() {
        assertEquals(LocalDate.of(2026, 12, 31), parse("Rent on the 31st").date)
        assertEquals(LocalDate.of(2026, 3, 30), parse("Rent on the 30th", LocalDateTime.of(2026, 2, 1, 9, 0)).date)
        assertEquals(LocalDate.of(2026, 3, 31), parse("Rent on the 31st", LocalDateTime.of(2026, 2, 1, 9, 0)).date)
        assertEquals(LocalDate.of(2027, 1, 1), parse("Party 1/1 at 0:00", LocalDateTime.of(2026, 12, 31, 23, 30)).date)
    }

    /** Found by fuzzing: "the 32nd" passed the "the Nth" pattern, then its day check gave null and `!!` threw. */
    @Test fun impossibleDayOfMonthIsJustText() {
        for (text in listOf("Pay on the 32nd", "Pay on the 0th", "Pay on the 99th", "the 45th")) {
            val p = parse(text)
            assertNull(text, p.date)
        }
    }

    /** Found by fuzzing: February 29 was dropped in a year without one instead of going to the next leap year. */
    @Test fun leapDayFindsTheNextLeapYear() {
        assertEquals(LocalDate.of(2028, 2, 29), parse("Leap party Feb 29").date)
        assertEquals(LocalDate.of(2028, 2, 29), parse("Leap party 29 February").date)
        assertEquals(LocalDate.of(2032, 2, 29), parse("Leap party Feb 29", LocalDateTime.of(2028, 3, 1, 9, 0)).date)
        assertNull(parse("Leap party Feb 29 2027").date)
        assertNull(parse("Nothing on Nov 31").date)
    }

    /** Found by fuzzing: huge numbers overflowed into negative lengths, or threw from toInt and LocalDate. */
    @Test fun hugeNumbersDoNotOverflow() {
        assertNull(check("Work for 99999999999h", monday, "en"))
        assertNull(check("Work for 2147483647 hours", monday, "en"))
        assertNull(check("Work for 2147483647 days", monday, "en"))
        assertNull(check("Trip in 999999999 years", monday, "en"))
        assertNull(check("Trip in 2000000000 months", monday, "en"))
        assertNull(check("Call remind me 2147483647 weeks before", monday, "en"))
        assertNull(check("Gym every Monday and Tuesday for 2000000000 weeks", monday, "en"))
        assertEquals(Duration.ofHours(30_000_000), parse("Work for 30000000 hours").duration)
    }

    /** Found by fuzzing: COUNT=0, or COUNT and UNTIL together, made RecurrenceRule throw out of parse. */
    @Test fun repeatEndsThatCannotBeARule() {
        assertEquals("FREQ=WEEKLY;BYDAY=TU", RRuleCodec.format(parse("Course every Tuesday 0 times").rule!!))
        assertEquals("FREQ=WEEKLY;BYDAY=TU", RRuleCodec.format(parse("Course every Tuesday for 0 weeks").rule!!))
        val both = parse("Standup daily until Dec 5 and every Monday 3 times").rule!!
        assertTrue(both.count == null || both.until == null)
    }

    /** Found by fuzzing: "for 3 hours" after "every year" became COUNT=3, since an hour fell through to YEARLY. */
    @Test fun aLengthAfterAYearlyRuleIsALength() {
        val p = parse("Party every year for 3 hours")
        assertEquals("FREQ=YEARLY", RRuleCodec.format(p.rule!!))
        assertEquals(Duration.ofHours(3), p.duration)
    }

    /** Found by fuzzing: "thurs" and "tues" end in s and their stems are days too, so they read as plurals and repeated. */
    @Test fun abbreviatedDaysEndingInSDoNotRepeat() {
        for (text in listOf("Meeting thurs at 3", "Meeting tues at 3", "Meeting on thurs")) assertNull(text, parse(text).rule)
        assertEquals("FREQ=WEEKLY;BYDAY=TH", RRuleCodec.format(parse("Meeting on thursdays").rule!!))
    }

    /** Found by fuzzing: "every other" that came to nothing left INTERVAL=2 behind for the next repeat word. */
    @Test fun abandonedEveryOtherLeavesNoInterval() {
        assertEquals("FREQ=DAILY", RRuleCodec.format(parse("Read every other page daily").rule!!))
        assertEquals("FREQ=DAILY", RRuleCodec.format(parse("Read every 3 pages daily").rule!!))
    }

    /** Found by fuzzing: a second date replaced the start but kept the first one's end date, which was then before it. */
    @Test fun aLaterDateDropsAStaleEndDate() {
        val p = parse("Trip Dec 5 to Dec 8 on Dec 20")
        val start = p.start(monday)!!
        assertTrue(p.end(monday, Duration.ofHours(1))!! > start)
    }

    /** Found by fuzzing: a reminder in months or years counted the number as minutes. */
    @Test fun remindersOnlyInMinutesToWeeks() {
        assertTrue(parse("Renew passport remind me 2 months before").reminders.none { it == 2 })
        assertEquals(listOf(2 * 10080), parse("Renew passport remind me 2 weeks before").reminders)
    }
}

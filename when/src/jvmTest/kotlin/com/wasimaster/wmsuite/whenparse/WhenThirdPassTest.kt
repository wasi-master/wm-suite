package com.wasimaster.wmsuite.whenparse

import kotlin.time.Duration
import com.wasimaster.wmsuite.time.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

/** Tonight's small hours, "halb 8" and bare hour ranges across noon, from the third pass. */
class WhenThirdPassTest {

    private val monday = LocalDateTime.of(2026, 11, 23, 10, 0)

    private fun parse(text: String, lang: String = "en", now: LocalDateTime = monday) = When.parse(text, now, lang)

    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    /** "tonight at 1" was 13:00 today and "tonight at 12" noon. */
    @Test fun tonightsSmallHoursAreTheNextDay() {
        val tuesday = LocalDate.of(2026, 11, 24)
        for ((text, time) in listOf(
            "Call tonight at 1" to t(1), "Call tonight at 12" to t(0), "Call tonight at 12:30" to t(0, 30),
            "Call tonight at 1am" to t(1), "Call tonight at midnight" to t(0), "Call at 2 tonight" to t(2),
        )) {
            val p = parse(text)
            assertEquals(text, LocalDateTime.of(tuesday, time), p.start(monday))
        }
        // The evening hours are still tonight's.
        assertEquals(LocalDateTime.of(2026, 11, 23, 20, 0), parse("Dinner tonight at 8").start(monday))
        assertEquals(LocalDateTime.of(2026, 11, 23, 23, 0), parse("Call tonight at 11").start(monday))
        assertEquals(LocalDateTime.of(2026, 11, 23, 13, 0), parse("Call tonight at 1pm").start(monday))
        // Already past midnight, tonight's 1 o'clock is the one still to come.
        val small = LocalDateTime.of(2026, 11, 24, 0, 30)
        assertEquals(LocalDateTime.of(2026, 11, 24, 1, 0), parse("Call tonight at 1", now = small).start(small))
        // A plain evening is no "tonight": "Monday evening at 1" keeps the afternoon reading.
        assertEquals(t(13), parse("Call Monday evening at 1").time)
    }

    /** "halb 8" read the 8 and dropped the half. */
    @Test fun halbIsHalfAnHourBefore() {
        assertEquals(t(7, 30), parse("Frühstück morgen um halb 8", "de").time)
        assertEquals(t(19, 30), parse("Essen heute abend um halb acht", "de").time)
        assertEquals(t(14, 30), parse("Treffen morgen um halb 3", "de").time)
        assertEquals(t(12, 30), parse("Essen morgen um halb eins", "de").time)
        assertEquals("Frühstück", parse("Frühstück morgen um halb 8", "de").title)
        // The half-hour length still reads.
        assertEquals(Duration.ofMinutes(30), parse("Treffen für eine halbe Stunde", "de").duration)
    }

    /** "Lunch 11-1" was no time at all. */
    @Test fun bareHoursAcrossNoonAreARange() {
        val p = parse("Lunch 11-1")
        assertEquals(listOf(t(11), t(13)), listOf(p.time, p.endTime))
        assertEquals("Lunch", p.title)
        assertEquals(listOf(t(9), t(17)), parse("Work 9-5").let { listOf(it.time, it.endTime) })
        assertEquals(listOf(t(10), t(14)), parse("Lunch Friday 10 to 2").let { listOf(it.time, it.endTime) })
        // Not a score, a count, or the days of a month.
        assertNull(parse("We won 3-5").time)
        assertNull(parse("Training 8-4 hours").endTime)
        assertEquals(LocalDate.of(2026, 12, 11), parse("Trip Dec 11-1").date)
    }
}

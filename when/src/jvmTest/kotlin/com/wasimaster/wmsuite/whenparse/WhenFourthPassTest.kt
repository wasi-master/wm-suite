package com.wasimaster.wmsuite.whenparse

import com.wasimaster.wmsuite.time.*
import com.wasimaster.wmsuite.calendar.RRuleCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

/** Where the third pass's new rules met each other or older phrasings, found by comparing old and new readings. */
class WhenFourthPassTest {

    private val monday = LocalDateTime.of(2026, 11, 23, 10, 0)

    private fun parse(text: String, lang: String = "en", now: LocalDateTime = monday) = When.parse(text, now, lang)

    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    /** Once "Mon-Fri" split into two days, "every Mon-Fri" repeated on Mondays alone and started on the Friday. */
    @Test fun everyDayRangeRepeatsOnEachDay() {
        val p = parse("Standup every Mon-Fri at 9")
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", p.rule?.let(RRuleCodec::format))
        assertEquals(LocalDate.of(2026, 11, 23), p.date)
        assertEquals("Standup", p.title)
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE", parse("Zahnarzt jede Woche Mo-Mi", "de").rule?.let(RRuleCodec::format))
        assertEquals("FREQ=WEEKLY;BYDAY=FR,SA,SU,MO", parse("Shift every Fri-Mon").rule?.let(RRuleCodec::format))
    }

    /** "lundis" is a plural weekday too; it read as one Monday. */
    @Test fun frenchPluralWeekdaysRepeat() {
        assertEquals("FREQ=WEEKLY;BYDAY=MO", parse("Dentiste les lundis à 15h", "fr").rule?.let(RRuleCodec::format))
        assertEquals("FREQ=WEEKLY;BYDAY=TU", parse("Tennis mardis", "fr").rule?.let(RRuleCodec::format))
        // "tues" and "thurs" are still single days.
        assertNull(parse("Call tues").rule)
    }

    /** "le 5 décembre à 9" became 5 to 9 December, and "pendant 2 heures" two o'clock. */
    @Test fun frenchAtBeforeAnHourIsNoDayRange() {
        val p = parse("Vacances le 5 décembre à 9 pendant 2 heures", "fr")
        assertEquals(LocalDate.of(2026, 12, 5), p.date)
        assertNull(p.endDate)
        assertEquals(t(9), p.time)
        assertEquals(120L, p.duration?.toMinutes())
        val q = parse("Réunion ce soir pendant 2 heures", "fr")
        assertEquals(t(20), q.time)
        assertEquals(120L, q.duration?.toMinutes())
        // "pour 20h" is still a time.
        assertEquals(t(20), parse("Dîner pour 20h", "fr").time)
    }

    /** An evening moved the start but not an end said in 24 hours: "9 bis 17 Uhr abends" ran 21 to 17. */
    @Test fun eveningKeepsTheEndAfterTheStart() {
        val p = parse("Zahnarzt von 9 bis 17 Uhr abends", "de")
        assertEquals(t(9), p.time)
        assertEquals(t(17), p.endTime)
        val q = parse("Party tonight 11-1")
        assertEquals(t(23), q.time)
        assertEquals(t(1), q.endTime)
        val r = parse("Dinner tonight from 8 to 10")
        assertEquals(t(20), r.time)
        assertEquals(t(22), r.endTime)
        val s = parse("Party tonight 10-12")
        assertEquals(t(22), s.time)
        assertEquals(t(0), s.endTime)
    }

    /** Two bare hours right after a day ran from the first and left "-8" in the title. */
    @Test fun hoursAfterADayAreARange() {
        val p = parse("Dinner Fri 6-8")
        assertEquals("Dinner", p.title)
        assertEquals(t(18), p.time)
        assertEquals(t(20), p.endTime)
        val q = parse("Lunch Mon-Wed 12-2")
        assertEquals(LocalDate.of(2026, 11, 25), q.endDate)
        assertEquals(t(12), q.time)
        assertEquals(t(14), q.endTime)
        // Ending before it starts, it is a score.
        val g = parse("Game Sat 3-1")
        assertEquals("Game 3-1", g.title)
        assertNull(g.time)
    }

    /** A range already read is not replaced by a later date: "until Dec 20" made the start 20 December. */
    @Test fun laterDateLeavesTheRange() {
        val p = parse("Meeting 5-8 Dec at 4 until Dec 20")
        assertEquals(LocalDate.of(2026, 12, 5), p.date)
        assertEquals(LocalDate.of(2026, 12, 8), p.endDate)
    }

    /** "10 times" after a range of days was ten o'clock; "3-5 al mediodía" ran from 5 to noon. */
    @Test fun countsAndScoresAreNoTimes() {
        val p = parse("Meeting from Dec 5 to 8 10 times")
        assertNull(p.time)
        assertEquals(t(12), parse("Partido 3-5 al mediodía", "es").time)
        assertNull(parse("Partido 3-5 al mediodía", "es").endTime)
    }
}

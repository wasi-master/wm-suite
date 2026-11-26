package com.wasimaster.wmsuite.whenparse

import com.wasimaster.wmsuite.time.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import java.util.Random

/** Ranges, other languages and token soup, from the second fuzzing pass. */
class WhenRangeLanguageTest {

    private val monday = LocalDateTime.of(2026, 11, 23, 10, 0)

    private fun parse(text: String, lang: String = "en", now: LocalDateTime = monday) = When.parse(text, now, lang)

    private fun times(p: Parsed) = listOf(p.time, p.endTime)

    private fun days(p: Parsed) = listOf(p.date, p.endDate)

    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)

    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    /** "11am-2" ended at 02:00, fifteen hours later. */
    @Test fun aMorningStartPullsABareEndIntoTheAfternoon() {
        assertEquals(listOf(t(11), t(14)), times(parse("Meet 11am-2")))
        assertEquals(listOf(t(9), t(17)), times(parse("Shift 9am-5")))
        assertEquals(listOf(t(8), t(10)), times(parse("Gym 8am-10")))
        // Past midnight is still overnight.
        assertEquals(listOf(t(22), t(2)), times(parse("Shift 10pm-2")))
    }

    /** "tonight from 8 to 10" moved the start to 20:00 and left the end at 10:00 the next morning. */
    @Test fun theEveningMovesBothEndsOfARange() {
        val p = parse("Party tonight from 8 to 10")
        assertEquals(listOf(t(20), t(22)), times(p))
        assertEquals(LocalDateTime.of(2026, 11, 23, 22, 0), p.end(monday, Duration.ofHours(1)))
        assertEquals(listOf(t(20), t(22)), times(parse("Talk from 8 to 10 in the evening")))
        assertEquals(listOf(t(22), t(2)), times(parse("Party tonight 10pm-2am")))
    }

    /** "Mon-Wed" with a hyphen was one word and stayed in the title; with an en dash it was a range. */
    @Test fun weekdayRangesWithAHyphen() {
        for (text in listOf("Off Mon-Wed", "Off Mon–Wed", "Off Mon - Wed")) {
            val p = parse(text)
            assertEquals(text, "Off", p.title)
            assertEquals(text, listOf(d(11, 23), d(11, 25)), days(p))
        }
        assertEquals(listOf(d(11, 23), d(11, 25)), days(parse("Urlaub Mo-Mi", "de")))
        // On a Tuesday, Monday is next week's and so is the Wednesday after it.
        assertEquals(listOf(d(11, 30), d(12, 2)), days(parse("Off Mon-Wed", now = monday.plusDays(1))))
        // Words with a hyphen in them are left alone.
        assertTrue(parse("Offsite all-day tomorrow").allDay)
    }

    /** "Dec 5-8" left "-8" in the title; "du 5 au 8 décembre" read as 17:00 to 20:00. */
    @Test fun dayRangesInOneMonth() {
        for ((lang, text) in listOf(
            "en" to "Trip Dec 5-8", "en" to "Trip 5-8 Dec", "en" to "Trip from 5 to 8 December", "fr" to "Voyage du 5 au 8 décembre",
            "de" to "Urlaub vom 5. bis 8. Dezember", "es" to "Viaje del 5 al 8 de diciembre",
        )) {
            val p = parse(text, lang)
            assertEquals("[$lang] $text", listOf(d(12, 5), d(12, 8)), days(p))
            assertEquals("[$lang] $text", null, p.time)
            assertEquals("[$lang] $text", 1, p.title.split(' ').size)
        }
        assertEquals(listOf(d(2, 28, 2027), d(3, 3, 2027)), days(parse("Trip 28 to 3 March")))
        // An hour after the day is still an hour.
        val p = parse("Party Dec 5 - 8 pm")
        assertEquals(listOf(d(12, 5), null), days(p))
        assertEquals(t(20), p.time)
    }

    @Test fun spanishTimes() {
        assertEquals(t(17), parse("Cita a las 5 de la tarde", "es").time)
        assertEquals("Cita", parse("Cita a las 5 de la tarde", "es").title)
        assertEquals(listOf(d(11, 24), t(9)), parse("Cita mañana a las 9", "es").let { listOf(it.date, it.time) })
        assertEquals(listOf(d(11, 24), t(9)), parse("Cena mañana por la mañana", "es").let { listOf(it.date, it.time) })
        // "de la mañana" is the morning, not tomorrow.
        val p = parse("Clase de 9 a 11 de la mañana", "es")
        assertEquals(listOf(t(9), t(11)), times(p))
        assertEquals(null, p.date)
    }

    @Test fun frenchAndGermanWords() {
        assertEquals("FREQ=WEEKLY;BYDAY=MO", parse("Cours tous les lundis", "fr").rule.toString())
        assertEquals(t(20), parse("Dîner à 8h du soir", "fr").time)
        assertEquals(Duration.ofMinutes(30), parse("Treffen für eine halbe Stunde", "de").duration)
        assertEquals(listOf(d(11, 24), t(8)), parse("Essen morgen früh", "de").let { listOf(it.date, it.time) })
    }

    /** Random runs of the words the rules look for, in every language: no throw, and no more than linear time. */
    @Test fun tokenSoupStaysQuick() {
        val r = Random(42)
        val vocab = listOf(
            "at", "on", "in", "for", "from", "to", "until", "every", "other", "next", "this", "the", "and", "-", "–", ",", "@", "remind", "me", "before",
            "1", "12", "31", "5pm", "11am", "Dec", "5th", "5.", "Monday", "Mon-Wed", "Mo-Mi", "tomorrow", "tonight", "de", "la", "a las", "del", "al", "du", "au",
            "vom", "bis", "tarde", "soir", "evening", "Room", "B", "times", "weeks", "hours", "half", "an", "eine", "halbe", "all day", "daily", "Dezember", "décembre",
        )
        var worst = 0L
        repeat(200) {
            val text = List(200 + r.nextInt(800)) { vocab[r.nextInt(vocab.size)] }.joinToString(" ")
            for (lang in listOf("en", "de", "es", "fr")) {
                val t0 = System.nanoTime()
                val p = When.parse(text, monday, lang)
                worst = maxOf(worst, (System.nanoTime() - t0) / 1_000_000)
                for (s in p.spans) assertTrue(s.start >= 0 && s.end <= text.length && s.start < s.end)
                val (a, b) = days(p)
                if (a != null && b != null) assertTrue(text, !b.isBefore(a))
            }
        }
        assertTrue("worst $worst ms", worst < 2_000)
    }
}

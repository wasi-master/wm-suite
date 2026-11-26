package com.wasimaster.wmsuite.whenparse

import kotlin.time.Duration
import kotlinx.datetime.LocalDate
import com.wasimaster.wmsuite.time.*
import com.wasimaster.wmsuite.calendar.RRuleCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.datetime.LocalDateTime

/** The corpus: each line a text and what it must read as. Every failure is listed at once. */
class WhenTest {
    private val now = LocalDateTime.of(2026, 11, 23, 10, 0) // a Monday

    private fun check(lang: String, cols: List<String>, failures: MutableList<String>) {
        val text = cols[0]
        val r = When.parse(text, now, lang)
        fun want(i: Int, got: String?) {
            val w = cols.getOrNull(i)?.trim() ?: return
            if (w.isEmpty()) return
            val g = got ?: "-"
            if (w != g) failures += "[$lang] \"$text\" column $i: wanted <$w> got <$g>   (${r})"
        }
        want(1, r.title)
        want(2, (r.start(now)?.toLocalDate() ?: r.date)?.toString())
        want(3, r.time?.toString())
        want(4, r.endTime?.toString() ?: r.endDate?.toString())
        want(5, r.duration?.toMinutes()?.toString())
        want(6, r.rule?.let(RRuleCodec::format))
        want(7, r.reminders.firstOrNull()?.toString())
        want(8, r.location)
        want(9, if (r.allDay) "true" else "-")
    }

    private fun lines(name: String) = javaClass.classLoader.getResource(name)!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    @Test fun english() {
        val failures = ArrayList<String>()
        for (cols in lines("en.tsv")) check("en", cols, failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun otherLanguages() {
        val failures = ArrayList<String>()
        for (cols in lines("others.tsv")) check(cols[0], cols.drop(1), failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun spansPointAtTheWords() {
        val text = "Lunch with Sam tomorrow at 1pm"
        val r = When.parse(text, now)
        assertEquals(listOf("tomorrow", "at 1pm"), r.spans.map { text.substring(it.start, it.end) })
        assertEquals(listOf(SpanKind.DATE, SpanKind.TIME), r.spans.map { it.kind })
    }

    @Test fun startAndEndCome() {
        val r = When.parse("Review tomorrow at 3pm", now)
        assertEquals(LocalDateTime.of(2026, 11, 24, 15, 0), r.start(now))
        assertEquals(LocalDateTime.of(2026, 11, 24, 16, 0), r.end(now, Duration.ofHours(1)))
        val n = When.parse("Next Friday party", now)
        assertEquals(listOf(LocalDate.of(2026, 11, 27)), n.alternatives)
    }

    @Test fun anyLanguageFindsTheRightOne() {
        assertEquals("de", When.parseAny("Zahnarzt morgen um 15 Uhr", now, "en").language)
        assertEquals("en", When.parseAny("Dentist tomorrow at 3pm", now, "en").language)
    }

    @Test fun usDatesMonthFirst() {
        // April 12th has passed this year, so it is next year's.
        assertEquals(LocalDate.of(2027, 4, 12), When.parse("Haircut 4/12", now, "en", Options(dayFirst = false)).date)
    }

    @Test fun numericDatesOfferTheOtherOrder() {
        val r = When.parse("Dentist 3/4", now, "en", Options(dayFirst = true))
        assertEquals(LocalDate.of(2027, 4, 3), r.date)
        assertEquals(listOf(LocalDate.of(2027, 3, 4)), r.alternatives)
        assertTrue(When.parse("Dentist 25/4", now, "en").alternatives.isEmpty())
        assertTrue(When.parse("Dentist 4/4", now, "en").alternatives.isEmpty())
    }
}

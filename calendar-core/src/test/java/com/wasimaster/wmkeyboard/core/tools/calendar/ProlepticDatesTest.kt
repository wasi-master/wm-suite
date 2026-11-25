package com.wasimaster.wmkeyboard.core.tools.calendar

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

/**
 * Dates before the 1582 switch: java.util.Calendar reads them as Julian, while EventDate's day
 * numbers are Gregorian, so the two disagreed by ten days and more.
 */
class ProlepticDatesTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun epochMillis(date: LocalDate, minute: Int = 0) = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + minute * 60_000L

    @Test fun millisAndBackAgreeWithJavaTime() {
        for (date in listOf(
            LocalDate.of(1582, 10, 4), LocalDate.of(1582, 10, 10), LocalDate.of(1582, 10, 15), LocalDate.of(1500, 2, 28), LocalDate.of(1500, 3, 1), LocalDate.of(1200, 2, 29),
            LocalDate.of(1066, 10, 14), LocalDate.of(1, 1, 1), LocalDate.of(1970, 1, 1), LocalDate.of(2026, 11, 25),
        )) {
            val e = EventDate(date.year, date.monthValue, date.dayOfMonth)
            assertEquals(date.toString(), epochMillis(date, 90), EventTimes.millis(e, 90, utc))
            assertEquals(date.toString(), e, EventDate.of(epochMillis(date, 90), utc))
            assertEquals(date.toString(), 90, EventTimes.minuteOfDay(epochMillis(date, 90), utc))
            // Day numbers and millis now count the same days.
            assertEquals(date.toString(), e.plusDays(1), EventDate.of(EventTimes.millis(e, 0, utc) + EventDraft.DAY_MS, utc))
        }
    }

    @Test fun yearsBeforeOneCountFromZero() {
        // 1 BC is the astronomical year 0, as java.time counts it.
        val bc = LocalDate.of(0, 6, 1)
        assertEquals(EventDate(0, 6, 1), EventDate.of(epochMillis(bc), utc))
        assertEquals(epochMillis(bc), EventTimes.millis(EventDate(0, 6, 1), 0, utc))
    }

    @Test fun anUntilBefore1582RoundTrips() {
        val start = EventDate(1500, 1, 1)
        val until = EventDate(1500, 3, 1)
        val r = Recurrence(Frequency.DAILY, end = RepeatEnd.Until(until))
        for (allDay in listOf(true, false)) {
            val text = RRule.encode(r, allDay, utc)
            assertEquals(text, RepeatEnd.Until(until), RRule.decode(text, start, utc)!!.end)
        }
        assertEquals(RepeatEnd.Until(EventDate(1500, 3, 1)), RRule.decode("FREQ=DAILY;UNTIL=15000301T235959Z", start, utc)!!.end)
    }

    @Test fun aThaiDefaultLocaleStillGivesGregorianYears() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("th-TH-u-ca-buddhist"))
            val date = LocalDate.of(2026, 11, 25)
            assertEquals(EventDate(2026, 11, 25), EventDate.of(epochMillis(date), utc))
            assertEquals(epochMillis(date), EventTimes.millis(EventDate(2026, 11, 25), 0, utc))
        } finally {
            Locale.setDefault(saved)
        }
    }
}

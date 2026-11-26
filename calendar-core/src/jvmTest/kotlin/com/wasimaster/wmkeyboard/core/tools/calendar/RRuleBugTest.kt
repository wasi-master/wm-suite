package com.wasimaster.wmkeyboard.core.tools.calendar

import com.wasimaster.wmsuite.calendar.RRuleCodec
import com.wasimaster.wmsuite.calendar.RecurrenceExpander
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wasimaster.wmsuite.time.of
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import java.util.Random

/** Rules the composer's model read wrongly, each the smallest case that showed it. */
class RRuleBugTest {

    private val dhaka = TimeZone.of("Asia/Dhaka")

    /** Sunday 1 November 2026. */
    private val sunday = EventDate(2026, 11, 1)

    /**
     * The model always writes WKST=MO. With weeks skipped, a Sunday week start groups SU,MO into one
     * week and Monday's into two, so re-encoding the decoded rule moved occurrences.
     */
    @Test fun aWeekStartThatChangesTheDaysStaysCustom() {
        val text = "FREQ=WEEKLY;INTERVAL=2;BYDAY=SU,MO;WKST=SU"
        val start = LocalDateTime.of(2026, 11, 1, 9, 0)
        val asWritten = RecurrenceExpander.expand(RRuleCodec.parse(text), start).take(6).toList()
        val asMonday = RecurrenceExpander.expand(RRuleCodec.parse("FREQ=WEEKLY;INTERVAL=2;BYDAY=SU,MO"), start).take(6).toList()
        assertNotEquals(asWritten, asMonday)
        assertEquals(text, RRule.decode(text, sunday, dhaka)!!.custom)
        // Google's usual WKST=SU with weekdays only groups them the same either way, so it still reads.
        assertFalse(RRule.decode("FREQ=WEEKLY;WKST=SU;INTERVAL=2;BYDAY=MO,WE", sunday, dhaka)!!.isCustom)
        assertFalse(RRule.decode("FREQ=WEEKLY;WKST=SU;BYDAY=SU,MO", sunday, dhaka)!!.isCustom)
    }

    @Test fun aPartGivenTwiceStaysCustom() {
        assertTrue(RRule.decode("FREQ=WEEKLY;BYDAY=MO;BYDAY=TU", sunday, dhaka)!!.isCustom)
        assertTrue(RRule.decode("FREQ=DAILY;COUNT=3;COUNT=5", sunday, dhaka)!!.isCustom)
    }

    @Test fun aLowerCasePrefixIsStillAPrefix() {
        assertEquals(Recurrence.daily(), RRule.decode("rrule:FREQ=DAILY", sunday, dhaka))
        assertEquals("FREQ=DAILY;COUNT=7", RRule.withCount("rrule:FREQ=DAILY;COUNT=10", 7))
    }

    /** A lenient Calendar rolled month 13 into the next year and called it an end date. */
    @Test fun anImpossibleUntilStaysCustom() {
        assertTrue(RRule.decode("FREQ=DAILY;UNTIL=20261340", sunday, dhaka)!!.isCustom)
        assertTrue(RRule.decode("FREQ=DAILY;UNTIL=20260230", sunday, dhaka)!!.isCustom)
        assertTrue(RRule.decode("FREQ=DAILY;UNTIL=20261231T250000Z", sunday, dhaka)!!.isCustom)
        assertEquals(RepeatEnd.Until(EventDate(2028, 2, 29)), RRule.decode("FREQ=DAILY;UNTIL=20280229", sunday, dhaka)!!.end)
    }

    /** Too many digits read as zero, and big parts wrapped round to a negative length. */
    @Test fun durationsTooLongForALongAreNotLengths() {
        assertNull(EventTimes.parseDuration("P99999999999999999999W"))
        assertNull(EventTimes.parseDuration("P9223372036854775807D"))
        assertEquals(3_600_000L, EventTimes.parseDuration("PT1H"))
        assertEquals(-86_400_000L, EventTimes.parseDuration("-P1D"))
    }

    @Test fun decodeNeverThrowsAndRoundTrips() {
        val pieces = listOf(
            "FREQ=DAILY", "FREQ=WEEKLY", "FREQ=MONTHLY", "FREQ=YEARLY", "FREQ=HOURLY", "FREQ=", "INTERVAL=2", "INTERVAL=0", "INTERVAL=x",
            "COUNT=5", "COUNT=0", "COUNT=", "UNTIL=20261231", "UNTIL=20261231T235959Z", "UNTIL=bad", "UNTIL=20261399",
            "BYDAY=MO", "BYDAY=MO,WE,FR", "BYDAY=2TU", "BYDAY=-1FR", "BYDAY=5FR", "BYDAY=+3SA", "BYDAY=XX", "BYDAY=", "BYSETPOS=2", "BYSETPOS=-1",
            "BYMONTHDAY=1", "BYMONTHDAY=31", "BYMONTHDAY=-1", "BYMONTH=11", "BYMONTH=2", "WKST=SU", "WKST=MO", "WKST=XX", "X-A=b", "=", "junk", "",
        )
        val r = Random(11)
        repeat(20_000) {
            val text = List(1 + r.nextInt(5)) { pieces[r.nextInt(pieces.size)] }.joinToString(";")
            val start = EventDate(2026, 1 + r.nextInt(12), 1 + r.nextInt(28))
            val rec = try {
                RRule.decode(text, start, dhaka)
            } catch (e: Exception) {
                throw AssertionError("\"$text\" threw $e", e)
            } ?: return@repeat
            if (rec.isCustom) return@repeat
            val again = RRule.encode(rec, allDay = false, zone = dhaka)
            assertEquals("\"$text\" -> \"$again\"", rec, RRule.decode(again, start, dhaka))
        }
    }
}

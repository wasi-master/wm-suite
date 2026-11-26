package com.wasimaster.wmsuite.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wasimaster.wmsuite.time.of
import com.wasimaster.wmsuite.time.plusDays
import com.wasimaster.wmsuite.time.plusMinutes
import com.wasimaster.wmsuite.time.withHour
import kotlinx.datetime.LocalDateTime
import java.util.Random

/**
 * COUNT rules skip ahead to [RecurrenceExpander.expand]'s `from` when each period holds the same
 * number of occurrences. Checked against the walk from DTSTART, which counts every one.
 */
class RecurrenceCountSkipTest {

    /** The walk: no `from`, so every period is visited, then cut at [from]. */
    private fun slow(rule: RecurrenceRule, start: LocalDateTime, from: LocalDateTime, n: Int) =
        RecurrenceExpander.expand(rule, start).dropWhile { it < from }.take(n).toList()

    private fun fast(rule: RecurrenceRule, start: LocalDateTime, from: LocalDateTime, n: Int) =
        RecurrenceExpander.expand(rule, start, from = from).take(n).toList()

    private val rules = listOf(
        "FREQ=DAILY", "FREQ=DAILY;INTERVAL=3", "FREQ=DAILY;BYHOUR=9,17", "FREQ=DAILY;BYHOUR=8,12,18;BYSETPOS=-1",
        "FREQ=WEEKLY", "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE,FR", "FREQ=WEEKLY;BYDAY=TU,TH;WKST=SU", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=1,-1",
        "FREQ=MONTHLY", "FREQ=MONTHLY;BYMONTHDAY=1,15", "FREQ=MONTHLY;BYMONTHDAY=-1", "FREQ=MONTHLY;BYDAY=2TU", "FREQ=MONTHLY;BYDAY=-1FR",
        "FREQ=MONTHLY;INTERVAL=5;BYDAY=1MO,3WE", "FREQ=MONTHLY;BYDAY=4SA,-1SU",
        "FREQ=YEARLY", "FREQ=YEARLY;INTERVAL=4", "FREQ=YEARLY;BYMONTH=11;BYDAY=4TH", "FREQ=YEARLY;BYMONTH=1,7;BYMONTHDAY=31",
        "FREQ=YEARLY;BYMONTH=2,3;BYMONTHDAY=28", "FREQ=YEARLY;BYMONTH=5;BYDAY=-1MO",
        // Not constant per period: these take the walk, and must still agree.
        "FREQ=MONTHLY;BYMONTHDAY=31", "FREQ=MONTHLY;BYDAY=MO", "FREQ=MONTHLY;BYDAY=5FR", "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29",
        "FREQ=MONTHLY;BYMONTHDAY=1,-28", "FREQ=YEARLY;BYDAY=20MO", "FREQ=DAILY;BYMONTH=2", "FREQ=HOURLY;INTERVAL=7",
    )

    @Test fun skippingAgreesWithTheWalk() {
        val random = Random(5545)
        var checked = 0
        for (text in rules) repeat(25) {
            val start = LocalDateTime.of(1990 + random.nextInt(40), 1 + random.nextInt(12), 1 + random.nextInt(28), random.nextInt(24), 30)
            val count = 1 + random.nextInt(if (random.nextBoolean()) 40 else 3000)
            val rule = RRuleCodec.parse("$text;COUNT=$count")
            val from = start.plusDays(random.nextInt(40_000).toLong()).plusMinutes(random.nextInt(1440).toLong())
            assertEquals("$text;COUNT=$count from $start to $from", slow(rule, start, from, 30), fast(rule, start, from, 30))
            checked++
        }
        assertTrue(checked > 0)
    }

    /** The point of it: a long COUNT read far from DTSTART without walking every period before. */
    @Test fun aFarFromIsQuick() {
        val rule = RRuleCodec.parse("FREQ=DAILY;BYHOUR=1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23;COUNT=2000000000")
        val start = LocalDateTime.of(1900, 1, 1, 0, 0)
        val from = LocalDateTime.of(2026, 11, 26, 0, 0)
        val t0 = System.nanoTime()
        val got = RecurrenceExpander.expand(rule, start, from = from).take(3).toList()
        assertEquals(listOf(from.withHour(1), from.withHour(2), from.withHour(3)), got)
        assertTrue("took ${(System.nanoTime() - t0) / 1_000_000} ms", System.nanoTime() - t0 < 2_000_000_000L)
    }

    /** Skipping still ends where the count runs out. */
    @Test fun aCountUsedUpBeforeFromGivesNothing() {
        val rule = RRuleCodec.parse("FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10")
        val start = LocalDateTime.of(2026, 1, 5, 9, 0)
        assertEquals(emptyList<LocalDateTime>(), RecurrenceExpander.expand(rule, start, from = LocalDateTime.of(2026, 6, 1, 0, 0)).toList())
        assertEquals(listOf(LocalDateTime.of(2026, 2, 4, 9, 0)), RecurrenceExpander.expand(rule, start, from = LocalDateTime.of(2026, 2, 3, 0, 0)).toList())
    }
}

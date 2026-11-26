package com.wasimaster.wmsuite.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.wasimaster.wmsuite.time.monthValue
import com.wasimaster.wmsuite.time.of
import com.wasimaster.wmsuite.time.toLocalDate
import com.wasimaster.wmsuite.time.toLocalTime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

/** The examples of RFC 5545 section 3.8.5.3, and the edge cases around them. */
class RecurrenceExpanderTest {

    private val ny = TimeZone.of("America/New_York")

    private fun at(text: String): LocalDateTime =
        LocalDateTime.of(text.substring(0, 4).toInt(), text.substring(4, 6).toInt(), text.substring(6, 8).toInt(),
            if (text.length > 8) text.substring(9, 11).toInt() else 9, if (text.length > 8) text.substring(11, 13).toInt() else 0)

    private fun run(start: String, rule: String, take: Int = 200, zone: TimeZone? = ny): List<LocalDateTime> =
        RecurrenceExpander.expand(RRuleCodec.parse(rule), at(start), zone).take(take).toList()

    private fun days(list: List<LocalDateTime>): List<String> = list.map { it.toLocalDate().toString() }

    private fun d(vararg dates: String) = dates.toList()

    @Test fun dailyTenTimes() {
        assertEquals((2..11).map { "1997-09-%02d".format(it) }, days(run("19970902", "FREQ=DAILY;COUNT=10")))
    }

    @Test fun dailyUntilChristmasEve() {
        val list = run("19970902", "FREQ=DAILY;UNTIL=19971224T000000Z")
        assertEquals(113, list.size)
        assertEquals(LocalDate.of(1997, 12, 23), list.last().toLocalDate())
    }

    @Test fun everyOtherDay() {
        assertEquals(d("1997-09-02", "1997-09-04", "1997-09-06"), days(run("19970902", "FREQ=DAILY;INTERVAL=2", take = 3)))
    }

    @Test fun everyTenDaysFiveTimes() {
        assertEquals(d("1997-09-02", "1997-09-12", "1997-09-22", "1997-10-02", "1997-10-12"), days(run("19970902", "FREQ=DAILY;INTERVAL=10;COUNT=5")))
    }

    @Test fun everyDayInJanuaryForThreeYears() {
        val list = run("19980101", "FREQ=YEARLY;UNTIL=20000131T140000Z;BYMONTH=1;BYDAY=SU,MO,TU,WE,TH,FR,SA")
        assertEquals(93, list.size)
        assertTrue(list.all { it.monthValue == 1 })
    }

    @Test fun weeklyTenTimes() {
        assertEquals(
            d("1997-09-02", "1997-09-09", "1997-09-16", "1997-09-23", "1997-09-30", "1997-10-07", "1997-10-14", "1997-10-21", "1997-10-28", "1997-11-04"),
            days(run("19970902", "FREQ=WEEKLY;COUNT=10")),
        )
    }

    @Test fun tuesdayAndThursdayForFiveWeeks() {
        assertEquals(
            d("1997-09-02", "1997-09-04", "1997-09-09", "1997-09-11", "1997-09-16", "1997-09-18", "1997-09-23", "1997-09-25", "1997-09-30", "1997-10-02"),
            days(run("19970902", "FREQ=WEEKLY;UNTIL=19971007T000000Z;WKST=SU;BYDAY=TU,TH")),
        )
    }

    @Test fun everyOtherWeekMondayWednesdayFriday() {
        val list = run("19970901", "FREQ=WEEKLY;INTERVAL=2;UNTIL=19971224T000000Z;WKST=SU;BYDAY=MO,WE,FR")
        assertEquals(25, list.size)
        assertEquals(
            d("1997-09-01", "1997-09-03", "1997-09-05", "1997-09-15", "1997-09-17", "1997-09-19", "1997-09-29"),
            days(list.take(7)),
        )
        assertEquals(LocalDate.of(1997, 12, 22), list.last().toLocalDate())
    }

    @Test fun everyOtherWeekTuesdayThursdayEightTimes() {
        assertEquals(
            d("1997-09-02", "1997-09-04", "1997-09-16", "1997-09-18", "1997-09-30", "1997-10-02", "1997-10-14", "1997-10-16"),
            days(run("19970902", "FREQ=WEEKLY;INTERVAL=2;COUNT=8;WKST=SU;BYDAY=TU,TH")),
        )
    }

    @Test fun firstFridayTenTimes() {
        assertEquals(
            d("1997-09-05", "1997-10-03", "1997-11-07", "1997-12-05", "1998-01-02", "1998-02-06", "1998-03-06", "1998-04-03", "1998-05-01", "1998-06-05"),
            days(run("19970905", "FREQ=MONTHLY;COUNT=10;BYDAY=1FR")),
        )
    }

    @Test fun firstAndLastSundayEveryOtherMonth() {
        assertEquals(
            d("1997-09-07", "1997-09-28", "1997-11-02", "1997-11-30", "1998-01-04", "1998-01-25", "1998-03-01", "1998-03-29", "1998-05-03", "1998-05-31"),
            days(run("19970907", "FREQ=MONTHLY;INTERVAL=2;COUNT=10;BYDAY=1SU,-1SU")),
        )
    }

    @Test fun secondToLastMonday() {
        assertEquals(
            d("1997-09-22", "1997-10-20", "1997-11-17", "1997-12-22", "1998-01-19", "1998-02-16"),
            days(run("19970922", "FREQ=MONTHLY;COUNT=6;BYDAY=-2MO")),
        )
    }

    @Test fun thirdToLastDayOfMonth() {
        assertEquals(
            d("1997-09-28", "1997-10-29", "1997-11-28", "1997-12-29", "1998-01-29", "1998-02-26"),
            days(run("19970928", "FREQ=MONTHLY;BYMONTHDAY=-3", take = 6)),
        )
    }

    @Test fun secondAndFifteenth() {
        assertEquals(
            d("1997-09-02", "1997-09-15", "1997-10-02", "1997-10-15", "1997-11-02", "1997-11-15", "1997-12-02", "1997-12-15", "1998-01-02", "1998-01-15"),
            days(run("19970902", "FREQ=MONTHLY;COUNT=10;BYMONTHDAY=2,15")),
        )
    }

    @Test fun firstAndLastDayOfMonth() {
        assertEquals(
            d("1997-09-30", "1997-10-01", "1997-10-31", "1997-11-01", "1997-11-30", "1997-12-01", "1997-12-31", "1998-01-01", "1998-01-31", "1998-02-01"),
            days(run("19970930", "FREQ=MONTHLY;COUNT=10;BYMONTHDAY=1,-1")),
        )
    }

    @Test fun every18MonthsTenthToFifteenth() {
        assertEquals(
            d("1997-09-10", "1997-09-11", "1997-09-12", "1997-09-13", "1997-09-14", "1997-09-15", "1999-03-10", "1999-03-11", "1999-03-12", "1999-03-13"),
            days(run("19970910", "FREQ=MONTHLY;INTERVAL=18;COUNT=10;BYMONTHDAY=10,11,12,13,14,15")),
        )
    }

    @Test fun everyTuesdayEveryOtherMonth() {
        assertEquals(
            d("1997-09-02", "1997-09-09", "1997-09-16", "1997-09-23", "1997-09-30", "1997-11-04", "1997-11-11", "1997-11-18", "1997-11-25", "1998-01-06"),
            days(run("19970902", "FREQ=MONTHLY;INTERVAL=2;BYDAY=TU", take = 10)),
        )
    }

    @Test fun juneAndJuly() {
        assertEquals(
            d("1997-06-10", "1997-07-10", "1998-06-10", "1998-07-10", "1999-06-10", "1999-07-10", "2000-06-10", "2000-07-10", "2001-06-10", "2001-07-10"),
            days(run("19970610", "FREQ=YEARLY;COUNT=10;BYMONTH=6,7")),
        )
    }

    @Test fun everyOtherYearInFirstQuarter() {
        assertEquals(
            d("1997-03-10", "1999-01-10", "1999-02-10", "1999-03-10", "2001-01-10", "2001-02-10", "2001-03-10", "2003-01-10", "2003-02-10", "2003-03-10"),
            days(run("19970310", "FREQ=YEARLY;INTERVAL=2;COUNT=10;BYMONTH=1,2,3")),
        )
    }

    @Test fun everyThirdYearByYearDay() {
        assertEquals(
            d("1997-01-01", "1997-04-10", "1997-07-19", "2000-01-01", "2000-04-09", "2000-07-18", "2003-01-01", "2003-04-10", "2003-07-19", "2006-01-01"),
            days(run("19970101", "FREQ=YEARLY;INTERVAL=3;COUNT=10;BYYEARDAY=1,100,200")),
        )
    }

    @Test fun twentiethMondayOfTheYear() {
        assertEquals(d("1997-05-19", "1998-05-18", "1999-05-17"), days(run("19970519", "FREQ=YEARLY;BYDAY=20MO", take = 3)))
    }

    @Test fun mondayOfWeekTwenty() {
        assertEquals(d("1997-05-12", "1998-05-11", "1999-05-17"), days(run("19970512", "FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO", take = 3)))
    }

    @Test fun mondayOfWeekOneCrossesIntoDecember() {
        assertEquals(d("1997-12-29", "1999-01-04", "2000-01-03"), days(run("19970902", "FREQ=YEARLY;BYWEEKNO=1;BYDAY=MO", take = 4).drop(1)))
    }

    @Test fun everyThursdayInMarch() {
        assertEquals(
            d("1997-03-13", "1997-03-20", "1997-03-27", "1998-03-05", "1998-03-12", "1998-03-19", "1998-03-26", "1999-03-04", "1999-03-11", "1999-03-18", "1999-03-25"),
            days(run("19970313", "FREQ=YEARLY;BYMONTH=3;BYDAY=TH", take = 11)),
        )
    }

    @Test fun thursdaysInSummer() {
        val list = days(run("19970605", "FREQ=YEARLY;BYDAY=TH;BYMONTH=6,7,8", take = 14))
        assertEquals(
            d("1997-06-05", "1997-06-12", "1997-06-19", "1997-06-26", "1997-07-03", "1997-07-10", "1997-07-17", "1997-07-24", "1997-07-31",
                "1997-08-07", "1997-08-14", "1997-08-21", "1997-08-28", "1998-06-04"),
            list,
        )
    }

    @Test fun fridayTheThirteenth() {
        val set = RecurrenceSet(at("19970902"), ny, listOf(RRuleCodec.parse("FREQ=MONTHLY;BYDAY=FR;BYMONTHDAY=13")), exdates = setOf(at("19970902")))
        assertEquals(d("1998-02-13", "1998-03-13", "1998-11-13", "1999-08-13", "2000-10-13"), days(set.occurrences().take(5).toList()))
    }

    @Test fun saturdayAfterFirstSunday() {
        assertEquals(
            d("1997-09-13", "1997-10-11", "1997-11-08", "1997-12-13", "1998-01-10", "1998-02-07", "1998-03-07", "1998-04-11", "1998-05-09", "1998-06-13"),
            days(run("19970913", "FREQ=MONTHLY;BYDAY=SA;BYMONTHDAY=7,8,9,10,11,12,13", take = 10)),
        )
    }

    @Test fun electionDay() {
        assertEquals(d("1996-11-05", "2000-11-07", "2004-11-02"), days(run("19961105", "FREQ=YEARLY;INTERVAL=4;BYMONTH=11;BYDAY=TU;BYMONTHDAY=2,3,4,5,6,7,8", take = 3)))
    }

    @Test fun thirdOfTuesdayWednesdayThursday() {
        assertEquals(d("1997-09-04", "1997-10-07", "1997-11-06"), days(run("19970904", "FREQ=MONTHLY;COUNT=3;BYDAY=TU,WE,TH;BYSETPOS=3")))
    }

    @Test fun secondToLastWeekday() {
        assertEquals(
            d("1997-09-29", "1997-10-30", "1997-11-27", "1997-12-30", "1998-01-29", "1998-02-26", "1998-03-30"),
            days(run("19970929", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-2", take = 7)),
        )
    }

    @Test fun everyFifteenMinutes() {
        val list = run("19970902", "FREQ=MINUTELY;INTERVAL=15;COUNT=6")
        assertEquals(listOf("09:00", "09:15", "09:30", "09:45", "10:00", "10:15"), list.map { it.toLocalTime().toString() })
    }

    @Test fun everyHourAndAHalf() {
        val list = run("19970902", "FREQ=MINUTELY;INTERVAL=90;COUNT=4")
        assertEquals(listOf("09:00", "10:30", "12:00", "13:30"), list.map { it.toLocalTime().toString() })
    }

    @Test fun everyTwentyMinutesDuringTheDayBothWays() {
        val daily = run("19970902", "FREQ=DAILY;BYHOUR=9,10,11,12,13,14,15,16;BYMINUTE=0,20,40", take = 30)
        val minutely = run("19970902", "FREQ=MINUTELY;INTERVAL=20;BYHOUR=9,10,11,12,13,14,15,16", take = 30)
        assertEquals(daily, minutely)
        assertEquals(LocalDateTime.of(1997, 9, 2, 16, 40), daily[23])
        assertEquals(LocalDateTime.of(1997, 9, 3, 9, 0), daily[24])
    }

    @Test fun weekStartChangesTheResult() {
        assertEquals(d("1997-08-05", "1997-08-10", "1997-08-19", "1997-08-24"), days(run("19970805", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=MO")))
        assertEquals(d("1997-08-05", "1997-08-17", "1997-08-19", "1997-08-31"), days(run("19970805", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=SU")))
    }

    @Test fun invalidDatesAreSkipped() {
        assertEquals(d("2007-01-15", "2007-01-30", "2007-02-15", "2007-03-15", "2007-03-30"), days(run("20070115", "FREQ=MONTHLY;BYMONTHDAY=15,30;COUNT=5")))
    }

    @Test fun leapDayYearly() {
        assertEquals(d("2024-02-29", "2028-02-29", "2032-02-29"), days(run("20240229", "FREQ=YEARLY", take = 3)))
    }

    @Test fun beyond2037() {
        val list = run("20360101", "FREQ=YEARLY;COUNT=5")
        assertEquals(2040, list.last().year)
    }

    @Test fun fromSkipsAheadWithoutChangingResults() {
        val rule = RRuleCodec.parse("FREQ=WEEKLY;INTERVAL=3;BYDAY=MO,TH")
        val all = RecurrenceExpander.expand(rule, at("20000103"), ny).takeWhile { it.year < 2031 }.toList()
        val from = LocalDateTime.of(2030, 6, 1, 0, 0)
        val skipped = RecurrenceExpander.expand(rule, at("20000103"), ny, from).takeWhile { it.year < 2031 }.toList()
        assertEquals(all.filter { it >= from }, skipped)
    }

    @Test fun neverEndingEmptyRuleStops() {
        assertTrue(run("20240101", "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30", take = 5).size == 1)
    }

    @Test fun rdatesAndExruleMerge() {
        val set = RecurrenceSet(
            at("20240101"), ny,
            rules = listOf(RRuleCodec.parse("FREQ=DAILY;COUNT=7")),
            rdates = listOf(at("20240103"), at("20240120")),
            exrules = listOf(RRuleCodec.parse("FREQ=DAILY;INTERVAL=2;COUNT=3")),
        )
        assertEquals(d("2024-01-02", "2024-01-04", "2024-01-06", "2024-01-07", "2024-01-20"), days(set.occurrences().toList()))
        assertEquals(5, set.count())
        assertNull(RecurrenceSet(at("20240101"), ny, rules = listOf(RRuleCodec.parse("FREQ=DAILY"))).count())
    }

    @Test fun codecRoundTripsAndKeepsUnknownParts() {
        val text = "FREQ=MONTHLY;UNTIL=20251231T235959Z;INTERVAL=2;BYDAY=1MO,-1FR;BYSETPOS=1;WKST=SU;X-NAME=keep"
        val rule = RRuleCodec.parse("RRULE:$text")
        assertEquals(text, RRuleCodec.format(rule))
        assertEquals(rule, RRuleCodec.parse(RRuleCodec.format(rule)))
        assertNull(RRuleCodec.parseOrNull("INTERVAL=2"))
        assertNull(RRuleCodec.parseOrNull("FREQ=DAILY;COUNT=2;UNTIL=20240101"))
    }
}

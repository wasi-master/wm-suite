@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.wasimaster.wmsuite.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.offsetAt
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/*
 * The java.time words the calendar was written in, over kotlinx-datetime and kotlin.time, so the
 * same rules run on the JVM, in a browser and in a native binary. Each one does what its
 * java.time namesake does; where java.time has a corner (a gap in a zone, a day past the end of
 * a month) the comment says which way it goes.
 *
 * The types are kotlinx's and kotlin.time's: LocalDate, LocalDateTime, LocalTime, DayOfWeek,
 * Month, YearMonth and TimeZone (for ZoneId and ZoneOffset) from kotlinx.datetime; Instant and
 * Duration from kotlin.time. Only [ZonedDateTime] is kept here, because kotlinx has none.
 */

// ---- Comparisons -------------------------------------------------------------------------

fun <T : Comparable<T>> T.isBefore(other: T): Boolean = this < other
fun <T : Comparable<T>> T.isAfter(other: T): Boolean = this > other
fun <T : Comparable<T>> T.isEqual(other: T): Boolean = compareTo(other) == 0

// ---- Clocks ------------------------------------------------------------------------------

// No Instant.now(): kotlin.time.Instant has a member of that name, deprecated as an error, and a
// member always wins over an extension. Use Clock.System.now().
fun Instant.Companion.ofEpochMilli(ms: Long): Instant = fromEpochMilliseconds(ms)
fun Instant.Companion.ofEpochSecond(s: Long): Instant = fromEpochSeconds(s)
val Instant.Companion.EPOCH: Instant get() = fromEpochMilliseconds(0)

fun LocalDate.Companion.now(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate = Clock.System.now().toLocalDateTime(zone).date
fun LocalDateTime.Companion.now(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDateTime = Clock.System.now().toLocalDateTime(zone)

/** The phone's (or computer's, or browser's) zone: ZoneId.systemDefault(). */
fun TimeZone.Companion.systemDefault(): TimeZone = currentSystemDefault()

/** ZoneId.of: throws [kotlinx.datetime.IllegalTimeZoneException] (an IllegalArgumentException) for an unknown id. */
fun zoneOf(id: String): TimeZone = TimeZone.of(id)

/** A zone, or null for an id this platform does not know. */
fun zoneOrNull(id: String?): TimeZone? = if (id.isNullOrBlank()) null else runCatching { TimeZone.of(id) }.getOrNull()

/** A fixed offset as a zone: ZoneOffset.ofTotalSeconds. */
fun fixedOffsetZone(totalSeconds: Int): TimeZone = kotlinx.datetime.FixedOffsetTimeZone(kotlinx.datetime.UtcOffset(seconds = totalSeconds))

// ---- Instant -----------------------------------------------------------------------------

fun Instant.toEpochMilli(): Long = toEpochMilliseconds()
val Instant.epochSecond: Long get() = epochSeconds
fun Instant.plusMillis(ms: Long): Instant = this + ms.milliseconds
fun Instant.plusSeconds(s: Long): Instant = this + s.seconds
fun Instant.minusSeconds(s: Long): Instant = this - s.seconds
fun Instant.minusMillis(ms: Long): Instant = this - ms.milliseconds
fun Instant.atZone(zone: TimeZone): ZonedDateTime = ZonedDateTime(toLocalDateTime(zone), zone, this)

/** Seconds since the epoch, cut to whole seconds: Instant.truncatedTo(SECONDS). */
fun Instant.truncatedToSeconds(): Instant = Instant.fromEpochSeconds(epochSeconds)
fun Instant.truncatedToMinutes(): Instant = Instant.fromEpochSeconds(Math2.floorDiv(epochSeconds, 60) * 60)

/** The offset from UTC [zone] has at this instant, in seconds. */
fun Instant.offsetSecondsIn(zone: TimeZone): Int = zone.offsetAt(this).totalSeconds

// ---- Duration ----------------------------------------------------------------------------

fun Duration.Companion.ofMillis(n: Long): Duration = n.milliseconds
fun Duration.Companion.ofSeconds(n: Long): Duration = n.seconds
fun Duration.Companion.ofMinutes(n: Long): Duration = n.minutes
fun Duration.Companion.ofHours(n: Long): Duration = n.hours
fun Duration.Companion.ofDays(n: Long): Duration = n.days
fun Duration.Companion.ofMinutes(n: Int): Duration = n.minutes
fun Duration.Companion.ofHours(n: Int): Duration = n.hours
fun Duration.Companion.ofDays(n: Int): Duration = n.days
fun Duration.Companion.ofSeconds(n: Int): Duration = n.seconds

/** Duration.between for instants: [b] minus [a], negative when [b] comes first. */
fun Duration.Companion.between(a: Instant, b: Instant): Duration = b - a

/** Duration.between for times of day: [b] minus [a], negative when [b] is earlier in the day. */
fun Duration.Companion.between(a: LocalTime, b: LocalTime): Duration = (b.toNanosecondOfDay() - a.toNanosecondOfDay()).nanoseconds

/** Duration.between for wall times: as if both were in UTC, so no zone's change comes into it. */
fun Duration.Companion.between(a: LocalDateTime, b: LocalDateTime): Duration = b.toInstant(TimeZone.UTC) - a.toInstant(TimeZone.UTC)

fun Duration.toMillis(): Long = inWholeMilliseconds
fun Duration.toSeconds(): Long = inWholeSeconds
fun Duration.toMinutes(): Long = inWholeMinutes
fun Duration.toHours(): Long = inWholeHours
fun Duration.toDays(): Long = inWholeDays
val Duration.seconds: Long get() = inWholeSeconds
val Duration.isZero: Boolean get() = this == Duration.ZERO
fun Duration.plusMinutes(n: Long): Duration = this + n.minutes
fun Duration.minusMinutes(n: Long): Duration = this - n.minutes
fun Duration.plusDays(n: Long): Duration = this + n.days
fun Duration.minusDays(n: Long): Duration = this - n.days
fun Duration.multipliedBy(n: Long): Duration = this * n.toDouble()

/** The minutes part, 0 to 59, of a duration of whole hours and minutes: Duration.toMinutesPart(). */
fun Duration.toMinutesPart(): Int = (inWholeMinutes % 60).toInt()
fun Duration.toHoursPart(): Int = (inWholeHours % 24).toInt()

// ---- LocalDate ---------------------------------------------------------------------------

fun LocalDate.Companion.of(year: Int, month: Int, day: Int): LocalDate = LocalDate(year, month, day)
fun LocalDate.Companion.of(year: Int, month: Month, day: Int): LocalDate = LocalDate(year, month, day)
fun LocalDate.Companion.ofEpochDay(day: Long): LocalDate = fromEpochDays(day)
/** Throws IllegalArgumentException for a day the year does not have (366 in a common year), as java.time throws DateTimeException. */
fun LocalDate.Companion.ofYearDay(year: Int, dayOfYear: Int): LocalDate {
    require(dayOfYear in 1..(if (isLeap(year)) 366 else 365)) { "No day $dayOfYear in $year" }
    return LocalDate(year, 1, 1).plusDays(dayOfYear - 1)
}

fun LocalDate.toEpochDay(): Long = toEpochDays()
val LocalDate.dayOfMonthValue: Int get() = day
val LocalDate.monthValue: Int get() = month.number
fun LocalDate.isLeapYear(): Boolean = isLeap(year)
fun LocalDate.lengthOfMonth(): Int = monthLength(year, month.number)
fun LocalDate.lengthOfYear(): Int = if (isLeap(year)) 366 else 365

fun LocalDate.plusDays(n: Long): LocalDate = plus(n, DateTimeUnit.DAY)
fun LocalDate.plusDays(n: Int): LocalDate = plus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Long): LocalDate = minus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Int): LocalDate = minus(n, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(n: Long): LocalDate = plus(n, DateTimeUnit.WEEK)
fun LocalDate.plusWeeks(n: Int): LocalDate = plus(n, DateTimeUnit.WEEK)
fun LocalDate.minusWeeks(n: Long): LocalDate = minus(n, DateTimeUnit.WEEK)
fun LocalDate.minusWeeks(n: Int): LocalDate = minus(n, DateTimeUnit.WEEK)

/** Months on, keeping the day where it fits and taking the month's last day where it does not (Jan 31 + 1 = Feb 28). */
fun LocalDate.plusMonths(n: Long): LocalDate = plus(n, DateTimeUnit.MONTH)
fun LocalDate.plusMonths(n: Int): LocalDate = plus(n, DateTimeUnit.MONTH)
fun LocalDate.minusMonths(n: Long): LocalDate = minus(n, DateTimeUnit.MONTH)
fun LocalDate.minusMonths(n: Int): LocalDate = minus(n, DateTimeUnit.MONTH)
fun LocalDate.plusYears(n: Long): LocalDate = plus(n, DateTimeUnit.YEAR)
fun LocalDate.plusYears(n: Int): LocalDate = plus(n, DateTimeUnit.YEAR)
fun LocalDate.minusYears(n: Long): LocalDate = minus(n, DateTimeUnit.YEAR)
fun LocalDate.minusYears(n: Int): LocalDate = minus(n, DateTimeUnit.YEAR)

/** Throws IllegalArgumentException where the day does not exist, as java.time throws DateTimeException. */
fun LocalDate.withDayOfMonth(day: Int): LocalDate = LocalDate(year, month, day)
fun LocalDate.withDayOfYear(dayOfYear: Int): LocalDate = LocalDate.ofYearDay(year, dayOfYear)

/** The same day in [month], or its last day where the month is shorter, as java.time does. */
fun LocalDate.withMonth(month: Int): LocalDate = LocalDate(year, month, minOf(day, monthLength(year, month)))
fun LocalDate.withYear(year: Int): LocalDate = LocalDate(year, month, minOf(day, monthLength(year, month.number)))

fun LocalDate.atStartOfDay(): LocalDateTime = LocalDateTime(this, LocalTime(0, 0))

/** The first moment of this day in [zone], after a gap if midnight falls in one: date.atStartOfDay(zone). */
fun LocalDate.atStartOfDay(zone: TimeZone): ZonedDateTime = atStartOfDayIn(zone).atZone(zone)
fun LocalDate.atTime(time: LocalTime): LocalDateTime = LocalDateTime(this, time)
fun LocalDate.atTime(hour: Int, minute: Int, second: Int = 0): LocalDateTime = LocalDateTime(this, LocalTime(hour, minute, second))

/**
 * Whole days from this to [other], negative when [other] comes first: ChronoUnit.DAYS.between(this, other).
 * Counted in Long, as java.time counts them: kotlinx's daysUntil stops at Int.MAX_VALUE.
 */
fun LocalDate.daysBetween(other: LocalDate): Long = other.toEpochDays() - toEpochDays()

/** Whole months from this to [other], a month counting once its day is reached: ChronoUnit.MONTHS.between. */
fun LocalDate.monthsBetween(other: LocalDate): Long {
    val a = (year * 12L + month.number - 1) * 32L + day
    val b = (other.year * 12L + other.month.number - 1) * 32L + other.day
    return (b - a) / 32
}

fun LocalDate.yearsBetween(other: LocalDate): Long = monthsBetween(other) / 12
fun LocalDate.weeksBetween(other: LocalDate): Long = daysBetween(other) / 7

fun LocalDate.yearMonthOf(): YearMonth = yearMonth

// TemporalAdjusters.

fun LocalDate.nextOrSame(dow: DayOfWeek): LocalDate = plusDays(((dow.isoDayNumber - dayOfWeek.isoDayNumber) + 7) % 7)
fun LocalDate.next(dow: DayOfWeek): LocalDate = plusDays(((dow.isoDayNumber - dayOfWeek.isoDayNumber) + 6) % 7 + 1)
fun LocalDate.previousOrSame(dow: DayOfWeek): LocalDate = minusDays(((dayOfWeek.isoDayNumber - dow.isoDayNumber) + 7) % 7)
fun LocalDate.previous(dow: DayOfWeek): LocalDate = minusDays(((dayOfWeek.isoDayNumber - dow.isoDayNumber) + 6) % 7 + 1)
fun LocalDate.firstDayOfMonth(): LocalDate = LocalDate(year, month, 1)
fun LocalDate.lastDayOfMonth(): LocalDate = LocalDate(year, month, lengthOfMonth())
fun LocalDate.firstDayOfNextMonth(): LocalDate = firstDayOfMonth().plusMonths(1)
fun LocalDate.firstDayOfYear(): LocalDate = LocalDate(year, 1, 1)
fun LocalDate.lastDayOfYear(): LocalDate = LocalDate(year, 12, 31)
fun LocalDate.firstInMonth(dow: DayOfWeek): LocalDate = firstDayOfMonth().nextOrSame(dow)
fun LocalDate.lastInMonth(dow: DayOfWeek): LocalDate = lastDayOfMonth().previousOrSame(dow)

/**
 * TemporalAdjusters.dayOfWeekInMonth: the [ordinal]th [dow] of this month (1 = first, -1 = last).
 * Like java.time, a fifth that does not exist runs on into the next month; callers that need
 * "no such day" check the month of the answer.
 */
fun LocalDate.dayOfWeekInMonth(ordinal: Int, dow: DayOfWeek): LocalDate = when {
    ordinal > 0 -> firstInMonth(dow).plusWeeks(ordinal - 1)
    ordinal < 0 -> lastInMonth(dow).minusWeeks(-ordinal - 1)
    else -> firstDayOfMonth().minusDays(1).previousOrSame(dow)
}

// ---- LocalTime ---------------------------------------------------------------------------

fun LocalTime.Companion.of(hour: Int, minute: Int, second: Int = 0, nano: Int = 0): LocalTime = LocalTime(hour, minute, second, nano)
val LocalTime.Companion.MIDNIGHT: LocalTime get() = LocalTime(0, 0)
val LocalTime.Companion.NOON: LocalTime get() = LocalTime(12, 0)
val LocalTime.Companion.MAX: LocalTime get() = LocalTime(23, 59, 59, 999_999_999)
fun LocalTime.Companion.ofSecondOfDay(s: Long): LocalTime {
    require(s in 0L until 86_400L) { "No second $s in a day" }
    return fromSecondOfDay(s.toInt())
}

fun LocalTime.toSecondOfDayLong(): Long = toSecondOfDay().toLong()
val LocalTime.minuteOfDay: Int get() = hour * 60 + minute

/** Wraps round midnight, as java.time does, keeping the seconds and the nanoseconds. */
fun LocalTime.plusMinutes(n: Long): LocalTime {
    val s = Math2.floorMod(toSecondOfDay() + Math2.floorMod(n, 1_440L) * 60, 86_400L).toInt()
    return LocalTime(s / 3_600, s / 60 % 60, s % 60, nanosecond)
}
fun LocalTime.minusMinutes(n: Long): LocalTime = plusMinutes(-n)
fun LocalTime.plusHours(n: Long): LocalTime = plusMinutes(Math2.floorMod(n, 24L) * 60)
fun LocalTime.minusHours(n: Long): LocalTime = plusHours(-Math2.floorMod(n, 24L))
fun LocalTime.withHour(h: Int): LocalTime = LocalTime(h, minute, second, nanosecond)
fun LocalTime.withMinute(m: Int): LocalTime = LocalTime(hour, m, second, nanosecond)
fun LocalTime.withSecond(s: Int): LocalTime = LocalTime(hour, minute, s, nanosecond)
fun LocalTime.withNano(n: Int): LocalTime = LocalTime(hour, minute, second, n)
fun LocalTime.truncatedToMinutes(): LocalTime = LocalTime(hour, minute)

// ---- LocalDateTime -----------------------------------------------------------------------

fun LocalDateTime.Companion.of(date: LocalDate, time: LocalTime): LocalDateTime = LocalDateTime(date, time)
fun LocalDateTime.Companion.of(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0, nano: Int = 0): LocalDateTime =
    LocalDateTime(year, month, day, hour, minute, second, nano)

/** The wall time [instant] has in [zone]: LocalDateTime.ofInstant. */
fun LocalDateTime.Companion.ofInstant(instant: Instant, zone: TimeZone): LocalDateTime = instant.toLocalDateTime(zone)

/** LocalDateTime.ofEpochSecond(s, nano, ZoneOffset.UTC). */
fun LocalDateTime.Companion.ofEpochSecondUtc(s: Long, nano: Int = 0): LocalDateTime =
    Instant.fromEpochSeconds(s, nano.toLong()).toLocalDateTime(TimeZone.UTC)

/** The far ends the store uses for "no bound". Every platform can hold these years. */
val LocalDateTime.Companion.FAR_PAST: LocalDateTime get() = LocalDateTime(1, 1, 1, 0, 0)
val LocalDateTime.Companion.FAR_FUTURE: LocalDateTime get() = LocalDateTime(9999, 12, 31, 23, 59, 59)
val LocalDate.Companion.FAR_PAST: LocalDate get() = LocalDate(1, 1, 1)
val LocalDate.Companion.FAR_FUTURE: LocalDate get() = LocalDate(9999, 12, 31)

fun LocalDateTime.toLocalDate(): LocalDate = date
fun LocalDateTime.toLocalTime(): LocalTime = time
val LocalDateTime.dayOfMonthValue: Int get() = day
val LocalDateTime.monthValue: Int get() = month.number

/** Seconds since the epoch, reading this wall time as UTC: toEpochSecond(ZoneOffset.UTC). */
fun LocalDateTime.toEpochSecondUtc(): Long = toInstant(TimeZone.UTC).epochSeconds

/** Wall arithmetic: 01:30 plus an hour is 02:30 whatever any zone does that night. */
operator fun LocalDateTime.plus(d: Duration): LocalDateTime = (toInstant(TimeZone.UTC) + d).toLocalDateTime(TimeZone.UTC)
operator fun LocalDateTime.minus(d: Duration): LocalDateTime = (toInstant(TimeZone.UTC) - d).toLocalDateTime(TimeZone.UTC)

fun LocalDateTime.plusNanos(n: Long): LocalDateTime = plus(n.nanoseconds)
fun LocalDateTime.plusSeconds(n: Long): LocalDateTime = plus(n.seconds)
fun LocalDateTime.minusSeconds(n: Long): LocalDateTime = minus(n.seconds)
fun LocalDateTime.plusMinutes(n: Long): LocalDateTime = plus(n.minutes)
fun LocalDateTime.plusMinutes(n: Int): LocalDateTime = plus(n.minutes)
fun LocalDateTime.minusMinutes(n: Long): LocalDateTime = minus(n.minutes)
fun LocalDateTime.minusMinutes(n: Int): LocalDateTime = minus(n.minutes)
fun LocalDateTime.plusHours(n: Long): LocalDateTime = plus(n.hours)
fun LocalDateTime.plusHours(n: Int): LocalDateTime = plus(n.hours)
fun LocalDateTime.minusHours(n: Long): LocalDateTime = minus(n.hours)
fun LocalDateTime.minusHours(n: Int): LocalDateTime = minus(n.hours)
fun LocalDateTime.plusDays(n: Long): LocalDateTime = LocalDateTime(date.plusDays(n), time)
fun LocalDateTime.plusDays(n: Int): LocalDateTime = LocalDateTime(date.plusDays(n), time)
fun LocalDateTime.minusDays(n: Long): LocalDateTime = LocalDateTime(date.minusDays(n), time)
fun LocalDateTime.minusDays(n: Int): LocalDateTime = LocalDateTime(date.minusDays(n), time)
fun LocalDateTime.plusWeeks(n: Long): LocalDateTime = LocalDateTime(date.plusWeeks(n), time)
fun LocalDateTime.plusWeeks(n: Int): LocalDateTime = LocalDateTime(date.plusWeeks(n), time)
fun LocalDateTime.minusWeeks(n: Long): LocalDateTime = LocalDateTime(date.minusWeeks(n), time)
fun LocalDateTime.plusMonths(n: Long): LocalDateTime = LocalDateTime(date.plusMonths(n), time)
fun LocalDateTime.plusMonths(n: Int): LocalDateTime = LocalDateTime(date.plusMonths(n), time)
fun LocalDateTime.minusMonths(n: Long): LocalDateTime = LocalDateTime(date.minusMonths(n), time)
fun LocalDateTime.minusMonths(n: Int): LocalDateTime = LocalDateTime(date.minusMonths(n), time)
fun LocalDateTime.plusYears(n: Long): LocalDateTime = LocalDateTime(date.plusYears(n), time)
fun LocalDateTime.plusYears(n: Int): LocalDateTime = LocalDateTime(date.plusYears(n), time)
fun LocalDateTime.minusYears(n: Long): LocalDateTime = LocalDateTime(date.minusYears(n), time)

fun LocalDateTime.withHour(h: Int): LocalDateTime = LocalDateTime(date, time.withHour(h))
fun LocalDateTime.withMinute(m: Int): LocalDateTime = LocalDateTime(date, time.withMinute(m))
fun LocalDateTime.withSecond(s: Int): LocalDateTime = LocalDateTime(date, time.withSecond(s))
fun LocalDateTime.withNano(n: Int): LocalDateTime = LocalDateTime(date, time.withNano(n))
fun LocalDateTime.withDayOfMonth(d: Int): LocalDateTime = LocalDateTime(date.withDayOfMonth(d), time)
fun LocalDateTime.with(date: LocalDate): LocalDateTime = LocalDateTime(date, time)
fun LocalDateTime.with(time: LocalTime): LocalDateTime = LocalDateTime(date, time)
fun LocalDateTime.truncatedToMinutes(): LocalDateTime = LocalDateTime(date, LocalTime(time.hour, time.minute))
fun LocalDateTime.truncatedToSeconds(): LocalDateTime = LocalDateTime(date, LocalTime(time.hour, time.minute, time.second))
fun LocalDateTime.truncatedToDays(): LocalDateTime = date.atStartOfDay()

/** This wall time in [zone]: local.atZone(zone). A time in a gap moves on by the gap; in an overlap it takes the earlier offset. */
fun LocalDateTime.atZone(zone: TimeZone): ZonedDateTime = ZonedDateTime.of(this, zone)

fun LocalDateTime.minutesBetween(other: LocalDateTime): Long = Duration.between(this, other).inWholeMinutes
fun LocalDateTime.secondsBetween(other: LocalDateTime): Long = Duration.between(this, other).inWholeSeconds

// ---- DayOfWeek and Month -----------------------------------------------------------------

/** java.time's DayOfWeek.getValue(): Monday 1 to Sunday 7. */
val DayOfWeek.value: Int get() = isoDayNumber
fun dayOfWeekOf(iso: Int): DayOfWeek = DayOfWeek(iso)
fun DayOfWeek.plus(days: Long): DayOfWeek = DayOfWeek((Math2.floorMod(isoDayNumber - 1 + days, 7L) + 1).toInt())
fun DayOfWeek.plus(days: Int): DayOfWeek = plus(days.toLong())
fun DayOfWeek.minus(days: Long): DayOfWeek = plus(-days)
fun DayOfWeek.minus(days: Int): DayOfWeek = plus(-days.toLong())

val Month.value: Int get() = number
fun monthOf(n: Int): Month = Month(n)
fun Month.plus(n: Long): Month = Month((Math2.floorMod(number - 1 + n, 12L) + 1).toInt())

// ---- YearMonth ---------------------------------------------------------------------------

fun yearMonthOf(year: Int, month: Int): YearMonth = YearMonth(year, month)
fun yearMonthFrom(date: LocalDate): YearMonth = date.yearMonth
fun YearMonth.atDay(day: Int): LocalDate = LocalDate(year, month, day)
fun YearMonth.atEndOfMonth(): LocalDate = LocalDate(year, month.number, monthLength(year, month.number))
fun YearMonth.lengthOfMonth(): Int = monthLength(year, month.number)
fun YearMonth.plusMonths(n: Long): YearMonth = atDay(1).plusMonths(n).yearMonth
fun YearMonth.plusMonths(n: Int): YearMonth = plusMonths(n.toLong())
fun YearMonth.minusMonths(n: Long): YearMonth = plusMonths(-n)
fun YearMonth.minusMonths(n: Int): YearMonth = plusMonths(-n.toLong())
fun YearMonth.plusYears(n: Int): YearMonth = plusMonths(n * 12L)
val YearMonth.monthValue: Int get() = month.number

// ---- ZonedDateTime -----------------------------------------------------------------------

/**
 * The little of java.time's ZonedDateTime the calendar uses: a wall time, its zone and the
 * instant they make. Built with [of], which resolves a wall time in a gap or an overlap the way
 * java.time does (on by the gap; the earlier offset).
 */
class ZonedDateTime internal constructor(
    val local: LocalDateTime,
    val zone: TimeZone,
    private val instant: Instant,
) : Comparable<ZonedDateTime> {
    fun toInstant(): Instant = instant
    fun toLocalDateTime(): LocalDateTime = local
    fun toLocalDate(): LocalDate = local.date
    fun toLocalTime(): LocalTime = local.time
    fun toEpochSecond(): Long = instant.epochSeconds
    val year: Int get() = local.year
    val month: Month get() = local.month
    val dayOfMonth: Int get() = local.day
    val dayOfWeek: DayOfWeek get() = local.dayOfWeek
    val hour: Int get() = local.hour
    val minute: Int get() = local.minute
    val offsetSeconds: Int get() = zone.offsetAt(instant).totalSeconds

    fun withZoneSameInstant(other: TimeZone): ZonedDateTime = ZonedDateTime(instant.toLocalDateTime(other), other, instant)

    /** The same wall time in [other]. */
    fun withZoneSameLocal(other: TimeZone): ZonedDateTime = of(local, other)

    fun plusDays(n: Long): ZonedDateTime = of(local.plusDays(n), zone)
    fun plusWeeks(n: Long): ZonedDateTime = of(local.plusWeeks(n), zone)
    fun plusMonths(n: Long): ZonedDateTime = of(local.plusMonths(n), zone)
    fun plusYears(n: Long): ZonedDateTime = of(local.plusYears(n), zone)

    /** Real time on, like java.time's plusHours and below: across a change the wall time shows it. */
    fun plus(d: Duration): ZonedDateTime = (instant + d).atZone(zone)
    fun minus(d: Duration): ZonedDateTime = (instant - d).atZone(zone)
    fun plusHours(n: Long): ZonedDateTime = plus(n.hours)
    fun plusMinutes(n: Long): ZonedDateTime = plus(n.minutes)

    override fun compareTo(other: ZonedDateTime): Int = instant.compareTo(other.instant)
    // The instant too, as java.time compares the offset: the two readings of an hour that comes twice differ.
    override fun equals(other: Any?): Boolean = other is ZonedDateTime && other.local == local && other.zone == zone && other.instant == instant
    override fun hashCode(): Int = local.hashCode() * 31 + zone.hashCode()
    override fun toString(): String = "$local[${zone.id}]"

    companion object {
        fun of(local: LocalDateTime, zone: TimeZone): ZonedDateTime {
            val i = local.toInstant(zone)
            // kotlinx puts a wall time in a gap on by the gap, as java.time does; the wall time
            // it lands on is the one kept.
            return ZonedDateTime(i.toLocalDateTime(zone), zone, i)
        }

        fun of(date: LocalDate, time: LocalTime, zone: TimeZone): ZonedDateTime = of(LocalDateTime(date, time), zone)

        fun ofInstant(instant: Instant, zone: TimeZone): ZonedDateTime = instant.atZone(zone)
    }
}

// ---- Calendar arithmetic -----------------------------------------------------------------

fun isLeap(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

fun monthLength(year: Int, month: Int): Int = when (month) {
    2 -> if (isLeap(year)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** Math.floorDiv and Math.floorMod, which common Kotlin lacks. */
object Math2 {
    fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        return if ((a % b != 0L) && ((a xor b) < 0)) q - 1 else q
    }

    fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b
    fun floorDiv(a: Int, b: Int): Int = floorDiv(a.toLong(), b.toLong()).toInt()
    fun floorMod(a: Int, b: Int): Int = floorMod(a.toLong(), b.toLong()).toInt()

    /** Math.addExact and Math.multiplyExact: an ArithmeticException where the answer does not fit. */
    fun addExact(a: Int, b: Int): Int {
        val r = a.toLong() + b
        if (r != r.toInt().toLong()) throw ArithmeticException("integer overflow")
        return r.toInt()
    }

    fun multiplyExact(a: Int, b: Int): Int {
        val r = a.toLong() * b
        if (r != r.toInt().toLong()) throw ArithmeticException("integer overflow")
        return r.toInt()
    }

    fun addExact(a: Long, b: Long): Long {
        val r = a + b
        // Overflow only when both have the same sign and the sum has the other.
        if (((a xor r) and (b xor r)) < 0) throw ArithmeticException("long overflow")
        return r
    }

    fun multiplyExact(a: Long, b: Long): Long {
        val r = a * b
        val big = (if (a < 0) -a else a) or (if (b < 0) -b else b)
        if (big ushr 31 != 0L && ((b != 0L && r / b != a) || (a == Long.MIN_VALUE && b == -1L))) throw ArithmeticException("long overflow")
        return r
    }
}

package com.wasimaster.wmsuite.platform

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import kotlinx.datetime.toJavaDayOfWeek
import kotlinx.datetime.toJavaMonth
import kotlinx.datetime.toKotlinDayOfWeek
import java.security.SecureRandom
import java.text.Normalizer
import java.time.format.TextStyle
import java.util.Locale

private val random by lazy { SecureRandom() }

actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

actual fun nfd(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)

actual fun localeTag(): String = Locale.getDefault().toLanguageTag()

actual fun uses24HourClock(): Boolean {
    // The JVM's own short time pattern for the locale: "HH:mm" or "h:mm a".
    val pattern = java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
        null, java.time.format.FormatStyle.SHORT, java.time.chrono.IsoChronology.INSTANCE, Locale.getDefault(),
    )
    return !pattern.contains('h') && !pattern.contains('K') && !pattern.contains('a')
}

actual fun regionFirstDayOfWeek(): DayOfWeek = java.time.temporal.WeekFields.of(Locale.getDefault()).firstDayOfWeek.toKotlinDayOfWeek()

actual fun monthName(month: Month, short: Boolean): String =
    month.toJavaMonth().getDisplayName(if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE, Locale.getDefault())
        .let { if (it.firstOrNull()?.isDigit() == true) EnglishNames.month(month, short) else it }

actual fun dayName(day: DayOfWeek, short: Boolean): String =
    day.toJavaDayOfWeek().getDisplayName(if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE, Locale.getDefault())
        .let { if (it.firstOrNull()?.isDigit() == true) EnglishNames.day(day, short) else it }

actual fun availableZoneIds(): Set<String> = java.time.ZoneId.getAvailableZoneIds()

actual val runsInBrowser: Boolean = false

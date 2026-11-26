@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.wasimaster.wmsuite.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.getenv
import platform.posix.open
import platform.posix.read

// The terminal build runs on macOS and Linux, both of which have /dev/urandom.
actual fun secureRandomBytes(size: Int): ByteArray {
    val out = ByteArray(size)
    if (size == 0) return out
    val fd = open("/dev/urandom", O_RDONLY)
    check(fd >= 0) { "No /dev/urandom" }
    try {
        var got = 0
        out.usePinned { pin ->
            while (got < size) {
                val n = read(fd, pin.addressOf(got), (size - got).convert()).toInt()
                check(n > 0) { "Short read from /dev/urandom" }
                got += n
            }
        }
    } finally {
        close(fd)
    }
    return out
}

actual fun nfd(s: String): String = LatinDecomposition.decompose(s)

private fun envLocale(): String? = listOf("LC_ALL", "LC_TIME", "LANG").firstNotNullOfOrNull { k -> getenv(k)?.toKString()?.takeIf { it.isNotBlank() && it != "C" && it != "POSIX" } }

/** "en_GB.UTF-8" as "en-GB". */
actual fun localeTag(): String = envLocale()?.substringBefore('.')?.substringBefore('@')?.replace('_', '-') ?: "en"

/** The regions that write 12-hour times; everyone else is taken to use 24. */
private val twelveHour = setOf("US", "CA", "AU", "NZ", "PH", "IN", "PK", "BD", "EG", "SA", "CO", "MX", "MY")

actual fun uses24HourClock(): Boolean = localeTag().substringAfter('-', "").uppercase() !in twelveHour

private val sundayFirst = setOf("US", "CA", "MX", "BR", "JP", "KR", "TW", "HK", "IL", "PH", "IN", "ZA", "SA", "PE", "CO", "VE", "GT", "PA", "DO", "PR")

actual fun regionFirstDayOfWeek(): DayOfWeek {
    val region = localeTag().substringAfter('-', "").uppercase()
    return when (region) {
        in sundayFirst -> DayOfWeek.SUNDAY
        "AE", "AF", "BH", "DZ", "EG", "IQ", "IR", "JO", "KW", "LY", "OM", "QA", "SD", "SY" -> DayOfWeek.SATURDAY
        else -> DayOfWeek.MONDAY
    }
}

// No locale data ships in the terminal build: English names, as the terminal's own tools use.
actual fun monthName(month: Month, short: Boolean): String = EnglishNames.month(month, short)

actual fun dayName(day: DayOfWeek, short: Boolean): String = EnglishNames.day(day, short)

actual fun availableZoneIds(): Set<String> = kotlinx.datetime.TimeZone.availableZoneIds

actual val runsInBrowser: Boolean = false

package com.wasimaster.wmsuite.platform

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month

/*
 * What the suite's plain-Kotlin modules need from the machine they run on, and nothing more:
 * randomness fit for keys, Unicode decomposition, and the person's language for names of days
 * and months. Each platform answers in its own source set (jvmMain, wasmJsMain, nativeMain).
 */

/** [size] bytes from the platform's secure random source (SecureRandom, crypto.getRandomValues, the kernel). */
expect fun secureRandomBytes(size: Int): ByteArray

/**
 * [s] in Unicode normal form D (accents split from their letters), for matching that ignores
 * accents. Where the platform has no normalizer, the Latin letters are decomposed from a table
 * and everything else is left as it is.
 */
expect fun nfd(s: String): String

/** The person's language as a BCP 47 tag, such as "en-GB"; "en" when the platform cannot say. */
expect fun localeTag(): String

/** Whether the person's clock shows 24 hours ("14:00") rather than 12 ("2 PM"). */
expect fun uses24HourClock(): Boolean

/** The day weeks start on for the person's region. */
expect fun regionFirstDayOfWeek(): DayOfWeek

/** A month's name in the person's language: "January", or "Jan" when [short]. */
expect fun monthName(month: Month, short: Boolean = false): String

/** A weekday's name in the person's language: "Monday", or "Mon" when [short]. */
expect fun dayName(day: DayOfWeek, short: Boolean = false): String

/** Every time zone id this platform knows, for a zone picker. */
expect fun availableZoneIds(): Set<String>

/** True in a web page, where every request is subject to CORS and the browser owns some headers. */
expect val runsInBrowser: Boolean

/** A random version 4 UUID, lower case with dashes. */
@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
fun randomUuid(): String = kotlin.uuid.Uuid.random().toString()

/** Accents and case dropped: "Café" and "cafe" match. */
fun foldForMatch(s: String): String = nfd(s).filter { Character2.isNotCombiningMark(it) }.lowercase()

internal object Character2 {
    /** Combining diacritical marks: the blocks NFD splits accents into. */
    fun isNotCombiningMark(c: Char): Boolean = c.code !in 0x0300..0x036F && c.code !in 0x1AB0..0x1AFF && c.code !in 0x1DC0..0x1DFF && c.code !in 0x20D0..0x20FF && c.code !in 0xFE20..0xFE2F
}

/** English names, for platforms with no locale data and as the fallback everywhere. */
object EnglishNames {
    val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    val days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    fun month(m: Month, short: Boolean): String = months[m.ordinal].let { if (short) it.take(3) else it }
    fun day(d: DayOfWeek, short: Boolean): String = days[d.ordinal].let { if (short) it.take(3) else it }
}

/**
 * NFD for the Latin letters, for platforms with no normalizer: each precomposed letter in
 * Latin-1 Supplement and Latin Extended-A as its base letter and combining mark.
 */
object LatinDecomposition {
    private const val FROM = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįİĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽž"
    private const val BASE = "AAAAAACEEEEIIIINOOOOOUUUUYaaaaaaceeeeiiiinooooouuuuyyAaAaAaCcCcCcCcDdEeEeEeEeEeGgGgGgGgHhIiIiIiIiIJjKkLlLlLlNnNnNnOoOoOoRrRrRrSsSsSsSsTtTtUuUuUuUuUuUuWwYyYZzZzZz"
    private const val MARK = "\u0300\u0301\u0302\u0303\u0308\u030A\u0327\u0300\u0301\u0302\u0308\u0300\u0301\u0302\u0308\u0303\u0300\u0301\u0302\u0303\u0308\u0300\u0301\u0302\u0308\u0301\u0300\u0301\u0302\u0303\u0308\u030A\u0327\u0300\u0301\u0302\u0308\u0300\u0301\u0302\u0308\u0303\u0300\u0301\u0302\u0303\u0308\u0300\u0301\u0302\u0308\u0301\u0308\u0304\u0304\u0306\u0306\u0328\u0328\u0301\u0301\u0302\u0302\u0307\u0307\u030C\u030C\u030C\u030C\u0304\u0304\u0306\u0306\u0307\u0307\u0328\u0328\u030C\u030C\u0302\u0302\u0306\u0306\u0307\u0307\u0327\u0327\u0302\u0302\u0303\u0303\u0304\u0304\u0306\u0306\u0328\u0328\u0307\u0302\u0302\u0327\u0327\u0301\u0301\u0327\u0327\u030C\u030C\u0301\u0301\u0327\u0327\u030C\u030C\u0304\u0304\u0306\u0306\u030B\u030B\u0301\u0301\u0327\u0327\u030C\u030C\u0301\u0301\u0302\u0302\u0327\u0327\u030C\u030C\u0327\u0327\u030C\u030C\u0303\u0303\u0304\u0304\u0306\u0306\u030A\u030A\u030B\u030B\u0328\u0328\u0302\u0302\u0302\u0302\u0308\u0301\u0301\u0307\u0307\u030C\u030C"

    fun decompose(s: String): String {
        if (s.all { it.code < 0xC0 }) return s
        val out = StringBuilder(s.length + 8)
        for (c in s) {
            val i = FROM.indexOf(c)
            if (i >= 0) out.append(BASE[i]).append(MARK[i]) else out.append(c)
        }
        return out.toString()
    }
}

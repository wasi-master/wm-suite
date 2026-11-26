package com.wasimaster.wmsuite.platform

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

// The bytes as hex, two digits each: a string crosses into Wasm with no browser library, where
// Int8Array (org.khronos.webgl) now lives outside the standard library.
private fun jsRandomHex(size: Int): String =
    js("Array.prototype.map.call(crypto.getRandomValues(new Uint8Array(size)), function (b) { return (b < 16 ? '0' : '') + b.toString(16); }).join('')")

actual fun secureRandomBytes(size: Int): ByteArray {
    if (size == 0) return ByteArray(0)
    val hex = jsRandomHex(size)
    return ByteArray(size) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

private fun jsNfd(s: String): String = js("s.normalize('NFD')")

actual fun nfd(s: String): String = jsNfd(s)

private fun jsLocale(): String = js("(navigator.languages && navigator.languages[0]) || navigator.language || 'en'")

actual fun localeTag(): String = runCatching { jsLocale() }.getOrDefault("en")

private fun jsHourCycle(): String = js("(new Intl.DateTimeFormat(undefined, { hour: 'numeric' }).resolvedOptions().hourCycle) || 'h23'")

actual fun uses24HourClock(): Boolean = runCatching { jsHourCycle() }.getOrDefault("h23").let { it == "h23" || it == "h24" }

// Intl.Locale's weekInfo (or getWeekInfo()) where the browser has it: 1 Monday to 7 Sunday.
private fun jsFirstDay(): Int = js(
    "(function(){ try { var l = new Intl.Locale(navigator.language || 'en'); var w = l.getWeekInfo ? l.getWeekInfo() : l.weekInfo; return (w && w.firstDay) || 1; } catch (e) { return 1; } })()"
)

actual fun regionFirstDayOfWeek(): DayOfWeek = DayOfWeek(jsFirstDay().coerceIn(1, 7))

private fun jsMonthName(m: Int, style: String): String =
    js("new Intl.DateTimeFormat(undefined, { month: style, timeZone: 'UTC' }).format(new Date(Date.UTC(2021, m - 1, 15)))")

// 2021-02-01 was a Monday, so day n (1 Monday to 7 Sunday) is 2021-01-31 + n.
private fun jsDayName(d: Int, style: String): String =
    js("new Intl.DateTimeFormat(undefined, { weekday: style, timeZone: 'UTC' }).format(new Date(Date.UTC(2021, 1, d)))")

actual fun monthName(month: Month, short: Boolean): String =
    runCatching { jsMonthName(month.number, if (short) "short" else "long") }.getOrElse { EnglishNames.month(month, short) }

actual fun dayName(day: DayOfWeek, short: Boolean): String =
    runCatching { jsDayName(day.isoDayNumber, if (short) "short" else "long") }.getOrElse { EnglishNames.day(day, short) }

private fun jsZones(): String = js("(Intl.supportedValuesOf ? Intl.supportedValuesOf('timeZone') : []).join(',')")

actual fun availableZoneIds(): Set<String> =
    (runCatching { jsZones() }.getOrDefault("").split(',').filter { it.isNotBlank() } + "UTC").toSet()

actual val runsInBrowser: Boolean = true

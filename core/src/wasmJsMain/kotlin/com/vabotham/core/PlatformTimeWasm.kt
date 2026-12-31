@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.core

private fun jsLocalParts(epochMillis: Double): String = js(
    """(function () {
        var d = new Date(epochMillis);
        return [d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getMinutes()].join(',');
    })()"""
)

private fun jsTzOffsetMinutes(epochMillis: Double): Int = js("new Date(epochMillis).getTimezoneOffset()")

private fun jsLocalToEpochMillis(year: Int, month: Int, day: Int, hour24: Int, minute: Int): Double =
    js("new Date(year, month - 1, day, hour24, minute, 0, 0).getTime()")

private fun jsLocalDateAddDays(year: Int, month: Int, day: Int, days: Int): String = js(
    """(function () {
        var d = new Date(Date.UTC(year, month - 1, day + days));
        return [d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate()].join(',');
    })()"""
)

private fun jsUtcMidnightMillis(year: Int, month: Int, day: Int): Double =
    js("Date.UTC(year, month - 1, day)")

private fun jsUtcDateParts(epochMillis: Double): String = js(
    """(function () {
        var d = new Date(epochMillis);
        return [d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate()].join(',');
    })()"""
)

private fun jsNowLocalDateParts(): String = js(
    """(function () {
        var d = new Date();
        return [d.getFullYear(), d.getMonth() + 1, d.getDate()].join(',');
    })()"""
)

private fun parseCsvInts(raw: String): IntArray =
    raw.split(',').map { it.trim().toIntOrNull() ?: 0 }.toIntArray()

actual fun platformEpochMillisToLocalParts(epochMillis: Long): LocalDateTimeParts {
    val parts = parseCsvInts(jsLocalParts(epochMillis.toDouble()))
    return LocalDateTimeParts(
        year = parts.getOrElse(0) { 1970 },
        month = parts.getOrElse(1) { 1 },
        day = parts.getOrElse(2) { 1 },
        hour = parts.getOrElse(3) { 0 },
        minute = parts.getOrElse(4) { 0 },
    )
}

// JS getTimezoneOffset returns UTC minus local; negate to match the "+07:00" offset convention.
actual fun platformCurrentTzOffsetMinutes(): Int = -jsTzOffsetMinutes(jsNowMillisLocal())

actual fun platformLocalDateTimeToUtcIso(year: Int, month: Int, day: Int, hour24: Int, minute: Int): String {
    val millis = jsLocalToEpochMillis(year, month, day, hour24, minute).toLong()
    val epochSecs = floorDiv(millis, 1000L)
    return UtcTime.formatUtcIso(epochSecs)
}

actual fun platformUtcIsoToLocalParts(utcIso: String): LocalDateTimeParts? {
    val epochSecs = try {
        UtcTime.parseIsoOffsetToUtcEpochSecs(utcIso)
    } catch (_: Throwable) {
        return null
    }
    return platformEpochMillisToLocalParts(epochSecs * 1000L)
}

actual fun platformNowLocalDateParts(): LocalDateParts {
    val parts = parseCsvInts(jsNowLocalDateParts())
    return LocalDateParts(
        year = parts.getOrElse(0) { 1970 },
        month = parts.getOrElse(1) { 1 },
        day = parts.getOrElse(2) { 1 },
    )
}

actual fun platformAddDaysToLocalDate(date: LocalDateParts, days: Int): LocalDateParts {
    val parts = parseCsvInts(jsLocalDateAddDays(date.year, date.month, date.day, days))
    return LocalDateParts(
        year = parts.getOrElse(0) { date.year },
        month = parts.getOrElse(1) { date.month },
        day = parts.getOrElse(2) { date.day },
    )
}

actual fun platformLocalDateToUtcMidnightMillis(date: LocalDateParts): Long =
    jsUtcMidnightMillis(date.year, date.month, date.day).toLong()

actual fun platformUtcEpochMillisToDateParts(epochMillis: Long): LocalDateParts {
    val parts = parseCsvInts(jsUtcDateParts(epochMillis.toDouble()))
    return LocalDateParts(
        year = parts.getOrElse(0) { 1970 },
        month = parts.getOrElse(1) { 1 },
        day = parts.getOrElse(2) { 1 },
    )
}

private fun jsNowMillisLocal(): Double = js("Date.now()")

private fun floorDiv(a: Long, b: Long): Long {
    var q = a / b
    if ((a xor b) < 0 && q * b != a) q -= 1
    return q
}

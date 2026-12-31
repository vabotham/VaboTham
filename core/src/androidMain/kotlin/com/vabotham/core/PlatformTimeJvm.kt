package com.vabotham.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

private fun parseEpochSecs(input: String): Long? = try {
    Instant.parse(input).epochSecond
} catch (_: Exception) {
    try { java.time.OffsetDateTime.parse(input).toInstant().epochSecond } catch (_: Exception) { null }
}

actual fun platformEpochMillisToLocalParts(epochMillis: Long): LocalDateTimeParts {
    val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    return LocalDateTimeParts(zdt.year, zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}

actual fun platformCurrentTzOffsetMinutes(): Int =
    Instant.now().atZone(ZoneId.systemDefault()).offset.totalSeconds / 60

actual fun platformLocalDateTimeToUtcIso(year: Int, month: Int, day: Int, hour24: Int, minute: Int): String {
    val instant = LocalDateTime.of(year, month, day, hour24, minute, 0)
        .atZone(ZoneId.systemDefault())
        .toInstant()
    return UtcTime.formatUtcIso(instant.epochSecond)
}

actual fun platformUtcIsoToLocalParts(utcIso: String): LocalDateTimeParts? {
    val secs = parseEpochSecs(utcIso) ?: return null
    val zdt = Instant.ofEpochSecond(secs).atZone(ZoneId.systemDefault())
    return LocalDateTimeParts(zdt.year, zdt.monthValue, zdt.dayOfMonth, zdt.hour, zdt.minute)
}

actual fun platformNowLocalDateParts(): LocalDateParts {
    val now = LocalDate.now()
    return LocalDateParts(now.year, now.monthValue, now.dayOfMonth)
}

actual fun platformAddDaysToLocalDate(date: LocalDateParts, days: Int): LocalDateParts {
    val d = LocalDate.of(date.year, date.month, date.day).plusDays(days.toLong())
    return LocalDateParts(d.year, d.monthValue, d.dayOfMonth)
}

actual fun platformLocalDateToUtcMidnightMillis(date: LocalDateParts): Long =
    LocalDate.of(date.year, date.month, date.day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

actual fun platformUtcEpochMillisToDateParts(epochMillis: Long): LocalDateParts {
    val d = Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDate()
    return LocalDateParts(d.year, d.monthValue, d.dayOfMonth)
}

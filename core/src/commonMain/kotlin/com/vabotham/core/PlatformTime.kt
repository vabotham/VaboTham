package com.vabotham.core

data class LocalDateParts(val year: Int, val month: Int, val day: Int)
data class LocalDateTimeParts(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int)

expect fun platformEpochMillisToLocalParts(epochMillis: Long): LocalDateTimeParts
expect fun platformCurrentTzOffsetMinutes(): Int
expect fun platformLocalDateTimeToUtcIso(year: Int, month: Int, day: Int, hour24: Int, minute: Int): String
expect fun platformUtcIsoToLocalParts(utcIso: String): LocalDateTimeParts?
expect fun platformNowLocalDateParts(): LocalDateParts
expect fun platformAddDaysToLocalDate(date: LocalDateParts, days: Int): LocalDateParts
expect fun platformLocalDateToUtcMidnightMillis(date: LocalDateParts): Long
expect fun platformUtcEpochMillisToDateParts(epochMillis: Long): LocalDateParts

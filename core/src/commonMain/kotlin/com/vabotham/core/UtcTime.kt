package com.vabotham.core

/**
 * Pure-Kotlin UTC ISO-8601 helpers (strict wire format YYYY-MM-DDTHH:MM:SSZ, fixed-offset
 * normalization, repeating reminder advance) without java.time so it compiles in KMP commonMain.
 */
object UtcTime {
    fun nowEpochSeconds(): Long = platformNowMillis() / 1000L

    fun nowUtcIso(): String = formatUtcIso(nowEpochSeconds())

    fun formatUtcIsoEpoch(epochSecs: Long): String = formatUtcIso(epochSecs)

    fun formatUtcIso(epochSecs: Long): String {
        val days = floorDiv(epochSecs, 86_400L)
        val sod = floorMod(epochSecs, 86_400L).toInt()
        val (year, month, day) = civilFromDays(days)
        val hour = sod / 3600
        val minute = (sod % 3600) / 60
        val second = sod % 60
        val sb = StringBuilder(20)
        appendPadded(sb, year, 4)
        sb.append('-')
        appendPadded(sb, month, 2)
        sb.append('-')
        appendPadded(sb, day, 2)
        sb.append('T')
        appendPadded(sb, hour, 2)
        sb.append(':')
        appendPadded(sb, minute, 2)
        sb.append(':')
        appendPadded(sb, second, 2)
        sb.append('Z')
        return sb.toString()
    }

    fun parseUtcIsoEpochSecs(input: String): Long {
        if (input.length != 20 || input[19] != 'Z') {
            throw KntException("invalid_timestamp", "timestamp must be strict UTC ISO-8601 (YYYY-MM-DDTHH:MM:SSZ)")
        }
        return parseIsoCoreUtc(input)
    }

    fun parseIsoOffsetToUtcEpochSecs(input: String): Long {
        if (input.length < 20) {
            throw KntException("invalid_timestamp", "timestamp must end with Z or ±HH:MM offset")
        }
        val base = parseIsoCoreUtc(input)
        var pos = 19
        if (pos < input.length && input[pos] == '.') {
            pos++
            val start = pos
            while (pos < input.length && input[pos] in '0'..'9') pos++
            if (pos == start) throw KntException("invalid_timestamp", "invalid fractional seconds")
        }
        if (pos + 1 == input.length && input[pos] == 'Z') return base
        if (pos + 6 != input.length || (input[pos] != '+' && input[pos] != '-') || input[pos + 3] != ':') {
            throw KntException("invalid_timestamp", "timestamp must end with Z or ±HH:MM offset")
        }
        val offH = digits(input, pos + 1, 2)
        val offM = digits(input, pos + 4, 2)
        if (offH < 0 || offH > 14 || offM < 0 || offM > 59 || (offH == 14 && offM != 0)) {
            throw KntException("invalid_timestamp", "invalid timezone offset")
        }
        val delta = offH * 3600L + offM * 60L
        val result = if (input[pos] == '+') base - delta else base + delta
        if (result < 0) throw KntException("invalid_timestamp", "timestamp before Unix epoch")
        return result
    }

    /**
     * Advances a repeating reminder preserving local wall-clock time via fixed tz offset minutes.
     * Returns empty string for non-repeating ("none"/empty) or invalid input.
     */
    fun advanceRepeatUtcIso(
        triggerUtcIso: String,
        repeatRule: String,
        tzOffsetMinutes: Int,
        minAfterUtcSecs: Long = 0L,
        anchorDay: Int? = null,
    ): String {
        if (repeatRule.isEmpty() || repeatRule == "none") return ""
        val base = try {
            parseIsoOffsetToUtcEpochSecs(triggerUtcIso)
        } catch (_: KntException) {
            return ""
        }
        val tz = tzOffsetMinutes.coerceIn(-840, 840)
        val tzSecs = tz * 60L
        var localSecs = base + tzSecs
        val triggerDay = civilFromDays(floorDiv(localSecs, 86_400L)).third
        val origDay = anchorDay?.takeIf { it in 1..31 } ?: triggerDay
        var days = floorDiv(localSecs, 86_400L)
        var secOfDay = floorMod(localSecs, 86_400L)

        fun stepOnce(): Boolean {
            when (repeatRule) {
                "daily" -> days += 1
                "weekly" -> days += 7
                "monthly" -> {
                    val (y, m, _) = civilFromDays(days)
                    var ny = y
                    var nm = m + 1
                    if (nm > 12) { nm = 1; ny += 1 }
                    val dim = daysInMonth(ny, nm)
                    val nd = minOf(origDay, dim)
                    days = daysFromCivil(ny, nm, nd)
                }
                "yearly" -> {
                    val (y, m, _) = civilFromDays(days)
                    val ny = y + 1
                    val nd = minOf(origDay, daysInMonth(ny, m))
                    days = daysFromCivil(ny, m, nd)
                }
                else -> return false
            }
            return true
        }

        if (!stepOnce()) return ""
        var nextUtc = days * 86_400L + secOfDay - tzSecs
        var guard = 0
        while (guard < 4096 && minAfterUtcSecs > 0L && nextUtc <= minAfterUtcSecs) {
            if (!stepOnce()) return ""
            nextUtc = days * 86_400L + secOfDay - tzSecs
            guard++
        }
        return formatUtcIso(nextUtc)
    }

    fun isOverdue(dueUtcIso: String?, nowEpochSecs: Long = nowEpochSeconds()): Boolean {
        if (dueUtcIso.isNullOrBlank()) return false
        val secs = try { parseUtcIsoEpochSecs(dueUtcIso) } catch (_: KntException) { return false }
        return secs < nowEpochSecs
    }

    fun isReminderDue(reminder: Reminder, nowEpochSecs: Long = nowEpochSeconds()): Boolean {
        if (reminder.deletedAt != null || reminder.dismissedAt != null || reminder.firedAt != null) return false
        val target = reminder.snoozedUntil ?: reminder.triggerAt
        val secs = try { parseUtcIsoEpochSecs(target) } catch (_: KntException) { return false }
        return secs <= nowEpochSecs
    }

    private fun parseIsoCoreUtc(input: String): Long {
        if (input.length < 19 || input[4] != '-' || input[7] != '-' ||
            input[10] != 'T' || input[13] != ':' || input[16] != ':') {
            throw KntException("invalid_timestamp", "invalid ISO-8601 datetime syntax")
        }
        val year = digits(input, 0, 4)
        val month = digits(input, 5, 2)
        val day = digits(input, 8, 2)
        val hour = digits(input, 11, 2)
        val minute = digits(input, 14, 2)
        val second = digits(input, 17, 2)
        if (year < 1970 || month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month) ||
            hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59) {
            throw KntException("invalid_timestamp", "timestamp calendar field out of range")
        }
        val days = daysFromCivil(year, month, day)
        val epoch = days * 86_400L + hour * 3600L + minute * 60L + second
        if (epoch < 0) throw KntException("invalid_timestamp", "invalid calendar date")
        return epoch
    }

    private fun digits(s: String, off: Int, len: Int): Int {
        if (off + len > s.length) return -1
        var v = 0
        for (i in 0 until len) {
            val c = s[off + i]
            if (c < '0' || c > '9') return -1
            v = v * 10 + (c - '0')
        }
        return v
    }

    private fun appendPadded(sb: StringBuilder, value: Int, width: Int) {
        val str = value.toString()
        repeat((width - str.length).coerceAtLeast(0)) { sb.append('0') }
        sb.append(str)
    }

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 0
    }

    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        var y = year.toLong()
        val m = month.toLong()
        if (month <= 2) y -= 1
        val era = if (y >= 0) y / 400 else (y - 399) / 400
        val yoe = y - era * 400
        val mp = if (month > 2) month - 3 else month + 9
        val doy = (153L * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    private fun civilFromDays(days: Long): Triple<Int, Int, Int> {
        val z = days + 719_468
        val era = if (z >= 0) z / 146_097 else (z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        var y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = mp + if (mp < 10) 3 else -9
        if (m <= 2) y += 1
        return Triple(y.toInt(), m.toInt(), d.toInt())
    }

    private fun dayOfWeek(daysSinceEpoch: Long): Int = floorMod(daysSinceEpoch + 4, 7).toInt()

    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if ((a xor b) < 0 && q * b != a) q -= 1
        return q
    }

    private fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b

    fun epochMillisToLocalParts(epochMillis: Long): LocalDateTimeParts =
        platformEpochMillisToLocalParts(epochMillis)

    /** Parses a strict `YYYY-MM-DD` date into calendar parts (invalid input returns null). */
    fun parseIsoDateParts(input: String): LocalDateParts? {
        if (input.length != 10 || input[4] != '-' || input[7] != '-') return null
        val year = digits(input, 0, 4)
        val month = digits(input, 5, 2)
        val day = digits(input, 8, 2)
        if (year < 1970 || month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month)) return null
        return LocalDateParts(year, month, day)
    }

    /** ISO weekday index for `YYYY-MM-DD`: Monday = 1 .. Sunday = 7 (null when invalid). */
    fun weekdayIndex(isoDate: String): Int? {
        val date = parseIsoDateParts(isoDate) ?: return null
        return weekdayIndex(date)
    }

    /** ISO weekday index for calendar parts: Monday = 1 .. Sunday = 7. */
    fun weekdayIndex(date: LocalDateParts): Int {
        val days = daysFromCivil(date.year, date.month, date.day)
        return ((dayOfWeek(days) + 6) % 7) + 1
    }

    /** Formats calendar parts as strict `YYYY-MM-DD`. */
    fun formatIsoDate(date: LocalDateParts): String {
        val sb = StringBuilder(10)
        appendPadded(sb, date.year, 4)
        sb.append('-')
        appendPadded(sb, date.month, 2)
        sb.append('-')
        appendPadded(sb, date.day, 2)
        return sb.toString()
    }

    /** Steps a local calendar date forward by one repeat interval (DST-safe; clamps month/year-end to [anchorDay]). */
    fun advanceLocalDateForRepeat(
        date: LocalDateParts,
        repeatRule: String,
        anchorDay: Int = date.day,
    ): LocalDateParts = when (repeatRule) {
        "daily" -> addDaysToLocalDate(date, 1)
        "weekly" -> addDaysToLocalDate(date, 7)
        "monthly" -> {
            var ny = date.year
            var nm = date.month + 1
            if (nm > 12) { nm = 1; ny += 1 }
            val nd = minOf(anchorDay.coerceAtLeast(1), daysInMonth(ny, nm))
            LocalDateParts(ny, nm, nd)
        }
        "yearly" -> {
            val ny = date.year + 1
            val nd = minOf(anchorDay.coerceAtLeast(1), daysInMonth(ny, date.month))
            LocalDateParts(ny, date.month, nd)
        }
        else -> date
    }

    /** Returns `fromDate` if it matches [targetIsoWeekday] (`1=Mon..7=Sun`), else the next matching day. */
    fun nextOccurrenceOfWeekday(fromDate: LocalDateParts, targetIsoWeekday: Int): LocalDateParts {
        val target = targetIsoWeekday.coerceIn(1, 7)
        val delta = (target - weekdayIndex(fromDate) + 7) % 7
        return if (delta == 0) fromDate else addDaysToLocalDate(fromDate, delta)
    }

    /** Local calendar day (1..31) of a UTC instant at a fixed timezone offset. */
    fun localDayForUtcIso(utcIso: String, tzOffsetMinutes: Int): Int? {
        val base = try {
            parseIsoOffsetToUtcEpochSecs(utcIso)
        } catch (_: KntException) {
            return null
        }
        val localSecs = base + tzOffsetMinutes.coerceIn(-840, 840) * 60L
        return civilFromDays(floorDiv(localSecs, 86_400L)).third
    }

    fun currentTzOffsetMinutes(): Int = platformCurrentTzOffsetMinutes()
    fun localDateTimeToUtcIso(date: LocalDateParts, hour24: Int, minute: Int): String =
        platformLocalDateTimeToUtcIso(date.year, date.month, date.day, hour24, minute)
    fun utcIsoToLocalParts(utcIso: String): LocalDateTimeParts? = platformUtcIsoToLocalParts(utcIso)
    fun nowLocalDateParts(): LocalDateParts = platformNowLocalDateParts()
    fun addDaysToLocalDate(date: LocalDateParts, days: Int): LocalDateParts = platformAddDaysToLocalDate(date, days)
    fun parseUtcEpochSecs(input: String): Long? = try { parseIsoOffsetToUtcEpochSecs(input) } catch (_: KntException) { null }
    fun localDateToUtcMidnightMillis(date: LocalDateParts): Long = platformLocalDateToUtcMidnightMillis(date)
    fun utcEpochMillisToDateParts(epochMillis: Long): LocalDateParts = platformUtcEpochMillisToDateParts(epochMillis)
}

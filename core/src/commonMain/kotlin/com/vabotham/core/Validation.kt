package com.vabotham.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

class KntException(val code: String, override val message: String) : RuntimeException(message)

object Limits {
    const val MAX_LIST_LIMIT = 200
    const val MAX_BOARDS_PER_USER = 25
    const val MAX_LANES_PER_BOARD = 30
    const val MAX_BOARD_LANES_READ = 50
    const val MAX_ACTIVE_CARDS_PER_BOARD = 500
    const val MAX_TEMPLATES_PER_BOARD = 25
    const val MAX_CHECKLISTS_PER_CARD = 100
    const val MAX_TAGS_PER_BOARD = 200
    const val MAX_REMINDERS_PER_CARD = 50
    const val MAX_REMINDERS_PER_USER = 1_000
    const val MAX_FOCUS_SESSIONS_PER_CARD = 500
    const val MAX_FOCUS_SESSIONS_PER_USER = 10_000

    const val MAX_TRELLO_IMPORT_BYTES = 2 * 1024 * 1024
    const val MAX_TRELLO_RAW_ARRAY_ITEMS = 2000
    const val MAX_TRELLO_LANES = 30
    const val MAX_TRELLO_ACTIVE_CARDS = 500
    const val MAX_TRELLO_ARCHIVED_CARDS = 500
    const val MAX_TRELLO_TAGS = 200
    const val MAX_TRELLO_CHECKLISTS_PER_CARD = 100
    const val MAX_TRELLO_DUE_REMINDER_MINUTES = 525_600L
    const val MAX_EXPORT_BYTES = 25 * 1024 * 1024
}

object Validation {
    const val MAX_NAME_LEN = 120
    const val MAX_BOARD_DESCRIPTION_LEN = 500
    const val MAX_CARD_TITLE_LEN = 200
    const val MAX_CHECKLIST_TEXT_LEN = 300
    const val MAX_CHECKLIST_LEN = MAX_CHECKLIST_TEXT_LEN
    const val MAX_DESCRIPTION_LEN = 20_000
    const val MIN_WIP_LIMIT = 1
    const val MAX_WIP_LIMIT = 999
    const val MIN_FOCUS_SECONDS = 60
    const val MAX_FOCUS_SECONDS = 4 * 60 * 60

    fun trim(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && isTrimChar(s[start])) start++
        while (end > start && isTrimChar(s[end - 1])) end--
        return if (start == 0 && end == s.length) s else s.substring(start, end)
    }

    private fun isTrimChar(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

    fun nonEmpty(field: String, raw: String, maxLen: Int): String = validateNonEmpty(field, raw, maxLen)

    fun description(raw: String): String = validateDescription(raw)

    fun focusSeconds(seconds: Int): Int = validateFocusSeconds(seconds)

    fun validateNonEmpty(field: String, raw: String, maxLen: Int): String {
        val trimmed = trim(raw)
        if (trimmed.isEmpty()) throw KntException("validation_error", "$field cannot be empty")
        if (utf8ByteLength(trimmed) > maxLen) {
            throw KntException("validation_error", "$field exceeds maximum length")
        }
        return trimmed
    }

    fun validateHexColor(color: String): String {
        if (utf8ByteLength(color) != 7 || color[0] != '#') {
            throw KntException("validation_error", "color must be #RRGGBB")
        }
        if (color.length != 7) {
            // A 7-byte UTF-8 string with non-ASCII characters has fewer UTF-16 chars; reject non-hex bytes.
            throw KntException("validation_error", "color must contain valid hex digits")
        }
        for (i in 1 until 7) {
            val c = color[i]
            val ok = (c in '0'..'9') || (c in 'a'..'f') || (c in 'A'..'F')
            if (!ok) throw KntException("validation_error", "color must contain valid hex digits")
        }
        return color
    }

    fun validateWipLimit(limit: Int?): Int? {
        if (limit == null) return null
        if (limit < MIN_WIP_LIMIT || limit > MAX_WIP_LIMIT) {
            throw KntException("validation_error", "WIP limit must be between 1 and 999")
        }
        return limit
    }

    fun validateDescription(raw: String): String {
        if (utf8ByteLength(raw) > MAX_DESCRIPTION_LEN) {
            throw KntException("validation_error", "description exceeds maximum length")
        }
        return raw
    }

    fun validateBoardDescription(raw: String): String {
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val trimmed = trim(normalized)
        if (utf8ByteLength(trimmed) > MAX_BOARD_DESCRIPTION_LEN) {
            throw KntException("validation_error", "board description exceeds maximum length")
        }
        return trimmed
    }

    fun validateFocusSeconds(seconds: Int): Int {
        if (seconds < MIN_FOCUS_SECONDS || seconds > MAX_FOCUS_SECONDS) {
            throw KntException("validation_error", "focus timer duration must be between 60 and 14400 seconds")
        }
        return seconds
    }

    fun utf8ByteLength(s: String): Int {
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val cp: Int
            if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                cp = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                i += 2
            } else {
                cp = c.code
                i += 1
            }
            bytes += when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
        }
        return bytes
    }

    fun utf8Truncate(s: String, maxBytes: Int): String {
        if (maxBytes <= 0 || s.isEmpty()) return ""
        if (utf8ByteLength(s) <= maxBytes) return s
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val cp: Int
            val chars: Int
            if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                cp = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                chars = 2
            } else {
                cp = c.code
                chars = 1
            }
            val len = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (bytes + len > maxBytes) break
            out.appendRange(s, i, i + chars)
            bytes += len
            i += chars
        }
        return out.toString()
    }

    fun cardMatchesFilter(cv: CardView, queryLower: String, requiredTagIds: Set<String>): Boolean {
        if (queryLower.isNotEmpty()) {
            val hit = cv.card.title.lowercase().contains(queryLower) ||
                cv.card.descriptionMd.lowercase().contains(queryLower)
            if (!hit) return false
        }
        if (requiredTagIds.isNotEmpty()) {
            val present = cv.tagIds.toSet()
            if (!requiredTagIds.all { it in present }) return false
        }
        return true
    }
}

@Serializable
enum class BoardTemplate(val dbStr: String, val defaultLanes: List<String>) {
    @SerialName("blank") Blank("blank", emptyList()),
    @SerialName("classic_kanban") ClassicKanban("classic_kanban", listOf("To Do", "In Progress", "Done")),
    @SerialName("weekly_planner") WeeklyPlanner("weekly_planner", listOf("This week", "Today", "Done")),
    @SerialName("daily_routines") DailyRoutines("daily_routines", listOf("Morning", "Afternoon", "Evening", "Done")),
    @SerialName("study_learning") StudyLearning("study_learning", listOf("To study", "Practicing", "Reviewed")),
    @SerialName("retro_start_stop_continue") RetroStartStopContinue("retro_start_stop_continue", listOf("Start", "Stop", "Continue"));

    companion object {
        fun fromDbStr(s: String?): BoardTemplate =
            entries.firstOrNull { it.dbStr == s } ?: ClassicKanban
    }
}

@Serializable
enum class ReminderKind(val dbStr: String) {
    @SerialName("at_due") AtDue("at_due"),
    @SerialName("before_15m") Before15m("before_15m"),
    @SerialName("before_1h") Before1h("before_1h"),
    @SerialName("custom") Custom("custom");

    companion object {
        fun fromDbStr(s: String?): ReminderKind =
            entries.firstOrNull { it.dbStr == s } ?: Custom
    }
}

@Serializable
enum class ReminderRepeat(val dbStr: String) {
    @SerialName("none") None("none"),
    @SerialName("daily") Daily("daily"),
    @SerialName("weekly") Weekly("weekly"),
    @SerialName("monthly") Monthly("monthly"),
    @SerialName("yearly") Yearly("yearly");

    companion object {
        fun fromDbStr(s: String?): ReminderRepeat =
            entries.firstOrNull { it.dbStr == s } ?: None
    }
}

package com.vabotham.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class LanePrefixMode(val dbStr: String) {
    @SerialName("none") None("none"),
    @SerialName("color") Color("color"),
    @SerialName("icon") Icon("icon");

    companion object {
        fun fromDbStr(value: String?): LanePrefixMode =
            entries.firstOrNull { it.dbStr == value } ?: Color
    }
}

@Serializable
enum class LaneIconKind(val dbStr: String) {
    @SerialName("builtin") Builtin("builtin"),
    @SerialName("emoji") Emoji("emoji");

    companion object {
        fun fromDbStr(value: String?): LaneIconKind? =
            entries.firstOrNull { it.dbStr == value }
    }
}

data class LanePrefixSpec(
    val mode: String,
    val iconKind: String? = null,
    val iconValue: String? = null,
)

/** Lane header prefix rules shared by server/client (FEATURE.md FEAT-LANE-07). */
object LaneIcons {
    // Full Unicode emoji sequences (ZWJ families, skin tones, flags) can exceed 16 UTF-8 bytes.
    const val MAX_EMOJI_BYTES = 64

    val BUILTIN: List<String> = listOf(
        "inbox", "list", "rocket", "flame", "clock", "target", "code", "bug",
        "check-circle", "star", "flag", "sparkles", "layers", "book", "lightbulb",
        "wrench", "shield", "heart", "play", "pause", "ban", "repeat", "archive", "calendar",
    )

    private val builtinSet = BUILTIN.toSet()

    fun validateMode(raw: String?): String {
        val mode = raw?.trim().orEmpty()
        if (mode != "none" && mode != "color" && mode != "icon") {
            throw KntException("validation_error", "prefix_mode must be none, color, or icon")
        }
        return mode
    }

    fun validateKind(raw: String?): String {
        val kind = raw?.trim().orEmpty()
        if (kind != "builtin" && kind != "emoji") {
            throw KntException("validation_error", "icon_kind must be builtin or emoji")
        }
        return kind
    }

    fun validateValue(kind: String, raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) throw KntException("validation_error", "icon_value cannot be empty")
        return when (validateKind(kind)) {
            "builtin" -> {
                if (value !in builtinSet) {
                    throw KntException("validation_error", "icon_value is not an allowed built-in icon")
                }
                value
            }
            else -> validateEmoji(value)
        }
    }

    fun validateEmoji(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) throw KntException("validation_error", "emoji icon cannot be empty")
        if (Validation.utf8ByteLength(value) > MAX_EMOJI_BYTES) {
            throw KntException("validation_error", "emoji icon exceeds 64 bytes")
        }
        for (ch in value) {
            if (ch.code < 0x20 || ch.code == 0x7F) {
                throw KntException("validation_error", "emoji icon contains control characters")
            }
        }
        if (graphemeClusters(value) > 2) {
            throw KntException("validation_error", "emoji icon must be 1-2 characters")
        }
        return value
    }

    /** Resolves create/patch prefix fields against existing values; clears icons for color/none. */
    fun resolve(
        modeRaw: String? = null,
        kindRaw: String? = null,
        valueRaw: String? = null,
        existingMode: String = "color",
        existingKind: String? = null,
        existingValue: String? = null,
    ): LanePrefixSpec {
        val mode = if (modeRaw == null) validateMode(existingMode) else validateMode(modeRaw)
        if (mode != "icon") return LanePrefixSpec(mode, null, null)
        val kind = validateKind(kindRaw ?: existingKind)
        val value = validateValue(kind, valueRaw ?: existingValue)
        return LanePrefixSpec(mode, kind, value)
    }

    /** Approximate Unicode grapheme cluster count (handles emoji variation selectors/ZWJ/skin tones). */
    fun graphemeClusters(value: String): Int {
        var clusters = 0
        var i = 0
        var joinNext = false
        while (i < value.length) {
            val cp = value.codePointAt(i)
            val chars = if (value[i].isHighSurrogate() && i + 1 < value.length) 2 else 1
            i += chars
            val modifier = cp == 0x200D || cp == 0xFE0E || cp == 0xFE0F ||
                cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F ||
                (cp in 0x0300..0x036F)
            if (modifier) {
                if (cp == 0x200D) joinNext = true
                continue
            }
            if (joinNext) {
                joinNext = false
                continue
            }
            clusters++
        }
        return clusters
    }

    private fun String.codePointAt(index: Int): Int {
        val c = this[index]
        if (c.isHighSurrogate() && index + 1 < length && this[index + 1].isLowSurrogate()) {
            return 0x10000 + ((c.code - 0xD800) shl 10) + (this[index + 1].code - 0xDC00)
        }
        return c.code
    }
}

/** Board prefix rules: accent color dot or emoji (no built-in icons). */
object BoardIcons {
    const val DEFAULT_MODE = "color"

    fun validateMode(raw: String?): String {
        val mode = raw?.trim().orEmpty()
        if (mode != "color" && mode != "icon") {
            throw KntException("validation_error", "prefix_mode must be color or icon")
        }
        return mode
    }

    fun validateKind(raw: String?): String {
        val kind = raw?.trim().orEmpty()
        if (kind != "emoji") {
            throw KntException("validation_error", "icon_kind must be emoji")
        }
        return kind
    }

    fun resolve(
        modeRaw: String? = null,
        kindRaw: String? = null,
        valueRaw: String? = null,
        existingMode: String = DEFAULT_MODE,
        existingKind: String? = null,
        existingValue: String? = null,
    ): LanePrefixSpec {
        val mode = if (modeRaw == null) validateMode(existingMode) else validateMode(modeRaw)
        if (mode != "icon") return LanePrefixSpec(mode, null, null)
        validateKind(kindRaw ?: existingKind)
        val value = LaneIcons.validateEmoji(valueRaw ?: existingValue.orEmpty())
        return LanePrefixSpec("icon", "emoji", value)
    }
}

data class TemplateLaneSpec(
    val name: String,
    val isDone: Boolean,
    val prefixMode: String,
    val iconKind: String?,
    val iconValue: String?,
)

object BoardTemplateLanes {
    private val classic = listOf(
        TemplateLaneSpec("To Do", false, "icon", "builtin", "inbox"),
        TemplateLaneSpec("In Progress", false, "icon", "builtin", "play"),
        TemplateLaneSpec("Done", true, "icon", "builtin", "check-circle"),
    )
    private val retro = listOf(
        TemplateLaneSpec("Start", false, "icon", "builtin", "play"),
        TemplateLaneSpec("Stop", false, "icon", "builtin", "ban"),
        TemplateLaneSpec("Continue", false, "icon", "builtin", "repeat"),
    )
    private val weeklyPlanner = listOf(
        TemplateLaneSpec("This week", false, "icon", "builtin", "calendar"),
        TemplateLaneSpec("Today", false, "icon", "builtin", "target"),
        TemplateLaneSpec("Done", true, "icon", "builtin", "check-circle"),
    )
    private val dailyRoutines = listOf(
        TemplateLaneSpec("Morning", false, "icon", "builtin", "clock"),
        TemplateLaneSpec("Afternoon", false, "icon", "builtin", "flame"),
        TemplateLaneSpec("Evening", false, "icon", "builtin", "star"),
        TemplateLaneSpec("Done", true, "icon", "builtin", "check-circle"),
    )
    private val studyLearning = listOf(
        TemplateLaneSpec("To study", false, "icon", "builtin", "book"),
        TemplateLaneSpec("Practicing", false, "icon", "builtin", "lightbulb"),
        TemplateLaneSpec("Reviewed", true, "icon", "builtin", "check-circle"),
    )

    fun forTemplate(template: BoardTemplate): List<TemplateLaneSpec> = when (template) {
        BoardTemplate.ClassicKanban -> classic
        BoardTemplate.WeeklyPlanner -> weeklyPlanner
        BoardTemplate.DailyRoutines -> dailyRoutines
        BoardTemplate.StudyLearning -> studyLearning
        BoardTemplate.RetroStartStopContinue -> retro
        BoardTemplate.Blank -> emptyList()
    }
}

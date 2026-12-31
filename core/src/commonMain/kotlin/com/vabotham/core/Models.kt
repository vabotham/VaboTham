package com.vabotham.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class BoardBackgroundPreset(val id: String) {
    Default("default"),
    DotGrid("dot_grid"),
    Grid("grid"),
    Crosshatch("crosshatch"),
    Diagonal("diagonal"),
    Waves("waves"),
    SoftGlow("soft_glow");

    companion object {
        val ALL_IDS: Set<String> = entries.map { it.id }.toSet()

        fun fromId(raw: String?): BoardBackgroundPreset =
            entries.firstOrNull { it.id == raw } ?: Default

        fun isValid(raw: String?): Boolean = raw != null && raw in ALL_IDS
    }
}

@Serializable
data class Board(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    val name: String,
    val description: String = "",
    val template: BoardTemplate = BoardTemplate.ClassicKanban,
    @SerialName("theme_accent") val themeAccent: String? = null,
    @SerialName("prefix_mode") val prefixMode: String = "color",
    @SerialName("icon_kind") val iconKind: String? = null,
    @SerialName("icon_value") val iconValue: String? = null,
    @SerialName("background_preset") val backgroundPreset: String = "default",
    @SerialName("sync_rev") val syncRev: Long = 1,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class Lane(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("board_id") val boardId: String,
    val name: String,
    val position: String,
    @SerialName("accent_color") val accentColor: String? = null,
    @SerialName("wip_limit") val wipLimit: Int? = null,
    @SerialName("is_collapsed") val isCollapsed: Boolean = false,
    @SerialName("is_done") val isDone: Boolean = false,
    @SerialName("prefix_mode") val prefixMode: String = "color",
    @SerialName("icon_kind") val iconKind: String? = null,
    @SerialName("icon_value") val iconValue: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class Card(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("board_id") val boardId: String,
    @SerialName("lane_id") val laneId: String,
    val title: String,
    @SerialName("description_md") val descriptionMd: String = "",
    val position: String,
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("is_archived") val isArchived: Boolean = false,
    @SerialName("is_template") val isTemplate: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class ChecklistItem(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("card_id") val cardId: String,
    val text: String,
    @SerialName("is_done") val isDone: Boolean = false,
    val position: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class Tag(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("board_id") val boardId: String,
    val name: String,
    val color: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class Reminder(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("card_id") val cardId: String,
    @SerialName("card_title") val cardTitle: String? = null,
    @SerialName("board_id") val boardId: String? = null,
    val kind: ReminderKind = ReminderKind.Custom,
    @SerialName("trigger_at") val triggerAt: String,
    @SerialName("repeat_rule") val repeatRule: ReminderRepeat = ReminderRepeat.None,
    @SerialName("tz_offset_minutes") val tzOffsetMinutes: Int = 0,
    @SerialName("repeat_anchor_day") val repeatAnchorDay: Int? = null,
    @SerialName("snoozed_until") val snoozedUntil: String? = null,
    @SerialName("fired_at") val firedAt: String? = null,
    @SerialName("dismissed_at") val dismissedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class CardView(
    val card: Card,
    @SerialName("tag_ids") val tagIds: List<String> = emptyList(),
    @SerialName("checklist_items") val checklistItems: List<ChecklistItem> = emptyList(),
)

@Serializable
data class BoardDetail(
    val board: Board,
    val lanes: List<Lane> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val cards: List<CardView> = emptyList(),
)

@Serializable
data class Page<T>(
    val items: List<T> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class InvalidationEvent(
    @SerialName("board_id") val boardId: String? = null,
    val entity: String,
    @SerialName("entity_id") val entityId: String? = null,
    val op: String? = null,
    val rev: Long? = null,
    @SerialName("updated_at") val updatedAt: String,
    val payload: JsonObject? = null,
)

@Serializable
data class ApiError(
    val code: String,
    val message: String,
)

@Serializable
data class ApiErrorEnvelope(
    val error: ApiError,
)

@Serializable
data class ImportSummary(
    val lanes: Int,
    val cards: Int,
    @SerialName("archived_cards") val archivedCards: Int,
    val tags: Int,
    @SerialName("checklist_items") val checklistItems: Int,
    val reminders: Int,
)

@Serializable
data class TrelloImportResponse(
    val board: Board,
    val lanes: List<Lane> = emptyList(),
    val cards: List<CardView> = emptyList(),
    val tags: List<Tag> = emptyList(),
    @SerialName("import_summary") val importSummary: ImportSummary,
)

@Serializable
data class CreateBoardRequest(
    val id: String? = null,
    val name: String? = null,
    val template: String? = null,
    @SerialName("theme_accent") val themeAccent: String? = null,
    @SerialName("include_sample_cards") val includeSampleCards: Boolean? = null,
)

@Serializable
data class CreateLaneRequest(
    val id: String? = null,
    val name: String? = null,
    @SerialName("accent_color") val accentColor: String? = null,
    @SerialName("wip_limit") val wipLimit: Int? = null,
    @SerialName("is_done") val isDone: Boolean? = null,
)

@Serializable
data class CreateCardRequest(
    val id: String? = null,
    val title: String? = null,
    val edge: String? = null,
)

@Serializable
data class CreateChecklistRequest(
    val id: String? = null,
    val text: String? = null,
)

@Serializable
data class CreateTagRequest(
    val id: String? = null,
    val name: String? = null,
    val color: String? = null,
)

@Serializable
data class CreateReminderRequest(
    val id: String? = null,
    @SerialName("trigger_at") val triggerAt: String? = null,
    val kind: String? = null,
    @SerialName("repeat_rule") val repeatRule: String? = null,
    @SerialName("tz_offset_minutes") val tzOffsetMinutes: Int? = null,
    @SerialName("repeat_anchor_day") val repeatAnchorDay: Int? = null,
)

@Serializable
data class SnoozeReminderRequest(
    @SerialName("snoozed_until") val snoozedUntil: String? = null,
)

@Serializable
data class MoveCardRequest(
    @SerialName("target_lane_id") val targetLaneId: String? = null,
    @SerialName("before_id") val beforeId: String? = null,
    @SerialName("after_id") val afterId: String? = null,
)

@Serializable
data class ReorderRequest(
    @SerialName("before_id") val beforeId: String? = null,
    @SerialName("after_id") val afterId: String? = null,
)

@Serializable
data class DeleteLaneRequest(
    val mode: String? = null,
    @SerialName("target_lane_id") val targetLaneId: String? = null,
)


/** Three-state patch field distinguishing omitted vs explicitly cleared to null. */
sealed interface PatchOpt<out T> {
    data object Unset : PatchOpt<Nothing>
    data object Clear : PatchOpt<Nothing>
    data class Set<T>(val value: T) : PatchOpt<T>
}

data class BoardPatch(
    val name: String? = null,
    val description: String? = null,
    val themeAccent: PatchOpt<String> = PatchOpt.Unset,
    val prefixMode: PatchOpt<String> = PatchOpt.Unset,
    val iconKind: PatchOpt<String> = PatchOpt.Unset,
    val iconValue: PatchOpt<String> = PatchOpt.Unset,
    val backgroundPreset: String? = null,
)

data class LanePatch(
    val name: String? = null,
    val accentColor: PatchOpt<String> = PatchOpt.Unset,
    val wipLimit: PatchOpt<Int> = PatchOpt.Unset,
    val isCollapsed: Boolean? = null,
    val isDone: Boolean? = null,
    val prefixMode: PatchOpt<String> = PatchOpt.Unset,
    val iconKind: PatchOpt<String> = PatchOpt.Unset,
    val iconValue: PatchOpt<String> = PatchOpt.Unset,
)

data class CardPatch(
    val title: String? = null,
    val descriptionMd: String? = null,
    val dueAt: PatchOpt<String> = PatchOpt.Unset,
    val isArchived: Boolean? = null,
    val isTemplate: Boolean? = null,
    val tagIds: List<String>? = null,
)

@Serializable
data class DuplicateCardRequest(
    val id: String? = null,
    val title: String? = null,
    @SerialName("target_lane_id") val targetLaneId: String? = null,
    @SerialName("include_description") val includeDescription: Boolean = true,
    @SerialName("include_tags") val includeTags: Boolean = true,
    @SerialName("include_checklists") val includeChecklists: Boolean = true,
    @SerialName("keep_checklist_state") val keepChecklistState: Boolean = false,
    @SerialName("due_at") val dueAt: String? = null,
)

data class ChecklistPatch(
    val text: String? = null,
    val isDone: Boolean? = null,
)

data class TagPatch(
    val name: String? = null,
    val color: String? = null,
)

enum class LaneDeleteMode { MoveCardsTo, DeleteCards }

package com.vabotham.shared.ui.components

import androidx.compose.runtime.Composable
import com.vabotham.core.LocalDateParts
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.UtcTime
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import com.vabotham.shared.state.UiArg
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.UiMessageKey
import com.vabotham.shared.ui.theme.KntAccentPresets
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun monthShortName(month: Int): String = when (month.coerceIn(1, 12)) {
    1 -> stringResource(Res.string.month_jan)
    2 -> stringResource(Res.string.month_feb)
    3 -> stringResource(Res.string.month_mar)
    4 -> stringResource(Res.string.month_apr)
    5 -> stringResource(Res.string.month_may)
    6 -> stringResource(Res.string.month_jun)
    7 -> stringResource(Res.string.month_jul)
    8 -> stringResource(Res.string.month_aug)
    9 -> stringResource(Res.string.month_sep)
    10 -> stringResource(Res.string.month_oct)
    11 -> stringResource(Res.string.month_nov)
    else -> stringResource(Res.string.month_dec)
}

@Composable
fun weekdayShortName(isoDate: String): String? = when (UtcTime.weekdayIndex(isoDate)) {
    1 -> stringResource(Res.string.weekday_mon)
    2 -> stringResource(Res.string.weekday_tue)
    3 -> stringResource(Res.string.weekday_wed)
    4 -> stringResource(Res.string.weekday_thu)
    5 -> stringResource(Res.string.weekday_fri)
    6 -> stringResource(Res.string.weekday_sat)
    7 -> stringResource(Res.string.weekday_sun)
    else -> null
}

@Composable
fun amPmLabel(hour24: Int): String = stringResource(if (hour24 < 12) Res.string.time_am else Res.string.time_pm)

@Composable
fun formatLocalDate(parts: LocalDateParts): String =
    stringResource(Res.string.date_month_day_year, monthShortName(parts.month), parts.day, parts.year)

@Composable
fun formatLocalTime12(hour24: Int, minute: Int): String {
    val hour12 = if (hour24 % 12 == 0) 12 else hour24 % 12
    val minutes = minute.toString().padStart(2, '0')
    return stringResource(Res.string.time_hour_minute, hour12, minutes, amPmLabel(hour24))
}

@Composable
private fun formatLocalDateTimeParts(parts: com.vabotham.core.LocalDateTimeParts): String {
    val hour12 = if (parts.hour % 12 == 0) 12 else parts.hour % 12
    return stringResource(
        Res.string.session_date_time,
        monthShortName(parts.month),
        parts.day,
        hour12,
        parts.minute.toString().padStart(2, '0'),
        amPmLabel(parts.hour),
    )
}

@Composable
fun formatLocalDateTimeAmPm(utcIso: String): String {
    val parts = UtcTime.utcIsoToLocalParts(utcIso) ?: return utcIso
    return formatLocalDateTimeParts(parts)
}

@Composable
fun formatSessionDate(iso: String): String = formatLocalDateTimeAmPm(iso)

@Composable
fun formatShortMonthDay(isoDate: String): String {
    val parts = UtcTime.parseIsoDateParts(isoDate) ?: return isoDate
    return stringResource(Res.string.date_month_day_short, monthShortName(parts.month), parts.day)
}

@Composable
fun formatDayWithWeekday(isoDate: String): String {
    val parts = UtcTime.parseIsoDateParts(isoDate) ?: return isoDate
    val weekday = weekdayShortName(isoDate) ?: return formatShortMonthDay(isoDate)
    return stringResource(Res.string.date_weekday_month_day, weekday, monthShortName(parts.month), parts.day)
}

/** "3:42 PM" — compact localized 12-hour sync timestamp for narrow rails (DEV-T2). */
@Composable
fun formatSyncTimeShort(epochMillis: Long): String {
    val parts = UtcTime.epochMillisToLocalParts(epochMillis)
    return formatLocalTime12(parts.hour, parts.minute)
}

/** "Synced 3:42 PM" (today) / "Synced Dec 23, 3:42 PM" — localized, 12-hour per DEV-T2. */
@Composable
fun formatSyncStatus(epochMillis: Long): String {
    val parts = UtcTime.epochMillisToLocalParts(epochMillis)
    val today = UtcTime.nowLocalDateParts()
    val sameDay = parts.year == today.year && parts.month == today.month && parts.day == today.day
    val stamp = if (sameDay) {
        formatLocalTime12(parts.hour, parts.minute)
    } else {
        formatLocalDateTimeParts(parts)
    }
    return stringResource(Res.string.sync_status_synced, stamp)
}

@Composable
fun repeatRuleLabel(rule: ReminderRepeat): String = when (rule) {
    ReminderRepeat.None -> stringResource(Res.string.repeat_once)
    ReminderRepeat.Daily -> stringResource(Res.string.repeat_daily)
    ReminderRepeat.Weekly -> stringResource(Res.string.repeat_weekly)
    ReminderRepeat.Monthly -> stringResource(Res.string.repeat_monthly)
    ReminderRepeat.Yearly -> stringResource(Res.string.repeat_yearly)
}

@Composable
fun reminderDismissLabel(rule: ReminderRepeat): String =
    if (rule != ReminderRepeat.None) stringResource(Res.string.reminder_done_next) else stringResource(Res.string.reminder_dismiss)

@Composable
fun accentPresetLabel(name: String): String = when (name) {
    "Indigo" -> stringResource(Res.string.color_indigo)
    "Blue" -> stringResource(Res.string.color_blue)
    "Sky" -> stringResource(Res.string.color_sky)
    "Cyan" -> stringResource(Res.string.color_cyan)
    "Teal" -> stringResource(Res.string.color_teal)
    "Emerald" -> stringResource(Res.string.color_emerald)
    "Green" -> stringResource(Res.string.color_green)
    "Lime" -> stringResource(Res.string.color_lime)
    "Amber" -> stringResource(Res.string.color_amber)
    "Orange" -> stringResource(Res.string.color_orange)
    "Coral" -> stringResource(Res.string.color_coral)
    "Rose" -> stringResource(Res.string.color_rose)
    "Red" -> stringResource(Res.string.color_red)
    "Pink" -> stringResource(Res.string.color_pink)
    "Fuchsia" -> stringResource(Res.string.color_fuchsia)
    "Purple" -> stringResource(Res.string.color_purple)
    "Violet" -> stringResource(Res.string.color_violet)
    "Slate" -> stringResource(Res.string.color_slate)
    else -> stringResource(Res.string.color_custom)
}

@Composable
fun emojiCategoryLabel(categoryId: String): String = when (categoryId) {
    "smileys" -> stringResource(Res.string.emoji_category_smileys)
    "people" -> stringResource(Res.string.emoji_category_people)
    "animals" -> stringResource(Res.string.emoji_category_animals)
    "food" -> stringResource(Res.string.emoji_category_food)
    "travel" -> stringResource(Res.string.emoji_category_travel)
    "activities" -> stringResource(Res.string.emoji_category_activities)
    "objects" -> stringResource(Res.string.emoji_category_objects)
    "symbols" -> stringResource(Res.string.emoji_category_symbols)
    "flags" -> stringResource(Res.string.emoji_category_flags)
    else -> categoryId
}

@Composable
fun focusStatusLabel(status: String): String =
    if (status == "stopped") stringResource(Res.string.focus_status_stopped) else stringResource(Res.string.focus_status_completed)

@Composable
fun localizedClientError(code: String?): String {
    val spec = mapClientErrorCode(code)
    return when (spec.key) {
        ClientErrorKey.Validation -> stringResource(Res.string.err_validation)
        ClientErrorKey.BadRequest -> stringResource(Res.string.err_bad_request)
        ClientErrorKey.Unauthorized -> stringResource(Res.string.err_unauthorized)
        ClientErrorKey.Forbidden -> stringResource(Res.string.err_forbidden)
        ClientErrorKey.NotFound -> stringResource(Res.string.err_not_found)
        ClientErrorKey.Conflict -> stringResource(Res.string.err_conflict)
        ClientErrorKey.QuotaExceeded -> stringResource(Res.string.err_quota_exceeded)
        ClientErrorKey.RateLimited -> stringResource(Res.string.err_rate_limited)
        ClientErrorKey.PayloadTooLarge -> stringResource(Res.string.err_payload_too_large)
        ClientErrorKey.UnsupportedMediaType -> stringResource(Res.string.err_unsupported_media_type)
        ClientErrorKey.Internal -> stringResource(Res.string.err_internal)
        ClientErrorKey.ClerkDeleteUnavailable -> stringResource(Res.string.err_clerk_delete_unavailable)
        ClientErrorKey.AccountDeleteIncomplete -> stringResource(Res.string.err_account_delete_partial)
        ClientErrorKey.AccountDeleteFailed -> stringResource(Res.string.err_account_delete_failed)
        ClientErrorKey.Network -> stringResource(Res.string.err_network)
        ClientErrorKey.BadResponse -> stringResource(Res.string.err_bad_response)
        ClientErrorKey.HttpStatus -> stringResource(Res.string.err_http_status, spec.httpStatus ?: 0)
        ClientErrorKey.Generic -> stringResource(Res.string.err_generic)
    }
}

@Composable
fun localizedTrelloError(error: com.vabotham.shared.data.TrelloImportError): String = when (error) {
    com.vabotham.shared.data.TrelloImportError.UnsupportedFile -> stringResource(Res.string.trello_error_unsupported_file)
    com.vabotham.shared.data.TrelloImportError.EmptyOrTooLarge -> stringResource(Res.string.trello_error_empty_or_too_large)
    com.vabotham.shared.data.TrelloImportError.InvalidJson -> stringResource(Res.string.trello_error_invalid_json)
    com.vabotham.shared.data.TrelloImportError.MissingBoardFields -> stringResource(Res.string.trello_error_missing_board_fields)
    com.vabotham.shared.data.TrelloImportError.TooManyItems -> stringResource(Res.string.trello_error_too_many_items)
    com.vabotham.shared.data.TrelloImportError.EmptyBoardName -> stringResource(Res.string.trello_error_empty_board_name)
    com.vabotham.shared.data.TrelloImportError.ListNotObject -> stringResource(Res.string.trello_error_list_not_object)
    com.vabotham.shared.data.TrelloImportError.ListMissingFields -> stringResource(Res.string.trello_error_list_missing_fields)
    com.vabotham.shared.data.TrelloImportError.EmptyListName -> stringResource(Res.string.trello_error_empty_list_name)
    com.vabotham.shared.data.TrelloImportError.ListClosedNotBoolean -> stringResource(Res.string.trello_error_list_closed_not_boolean)
    com.vabotham.shared.data.TrelloImportError.ListPosNotNumeric -> stringResource(Res.string.trello_error_list_pos_not_numeric)
    com.vabotham.shared.data.TrelloImportError.TooManyLists -> stringResource(Res.string.trello_error_too_many_lists)
    com.vabotham.shared.data.TrelloImportError.LabelsNotArray -> stringResource(Res.string.trello_error_labels_not_array)
    com.vabotham.shared.data.TrelloImportError.TooManyLabelsInFile -> stringResource(Res.string.trello_error_too_many_labels_items)
    com.vabotham.shared.data.TrelloImportError.LabelNotObject -> stringResource(Res.string.trello_error_label_not_object)
    com.vabotham.shared.data.TrelloImportError.LabelMissingId -> stringResource(Res.string.trello_error_label_missing_id)
    com.vabotham.shared.data.TrelloImportError.LabelNameInvalid -> stringResource(Res.string.trello_error_label_name_invalid)
    com.vabotham.shared.data.TrelloImportError.LabelColorInvalid -> stringResource(Res.string.trello_error_label_color_invalid)
    com.vabotham.shared.data.TrelloImportError.LabelLimitExceeded -> stringResource(Res.string.trello_error_label_limit)
    com.vabotham.shared.data.TrelloImportError.CardNotObject -> stringResource(Res.string.trello_error_card_not_object)
    com.vabotham.shared.data.TrelloImportError.CardMissingFields -> stringResource(Res.string.trello_error_card_missing_fields)
    com.vabotham.shared.data.TrelloImportError.EmptyCardTitle -> stringResource(Res.string.trello_error_empty_card_title)
    com.vabotham.shared.data.TrelloImportError.CardClosedNotBoolean -> stringResource(Res.string.trello_error_card_closed_not_boolean)
    com.vabotham.shared.data.TrelloImportError.CardDueCompleteNotBoolean -> stringResource(Res.string.trello_error_card_due_complete_not_boolean)
    com.vabotham.shared.data.TrelloImportError.CardDescNotString -> stringResource(Res.string.trello_error_card_desc_not_string)
    com.vabotham.shared.data.TrelloImportError.CardPosNotNumeric -> stringResource(Res.string.trello_error_card_pos_not_numeric)
    com.vabotham.shared.data.TrelloImportError.CardDueTypeInvalid -> stringResource(Res.string.trello_error_card_due_type_invalid)
    com.vabotham.shared.data.TrelloImportError.CardDueInvalid -> stringResource(Res.string.trello_error_card_due_invalid)
    com.vabotham.shared.data.TrelloImportError.CardLabelsNotArray -> stringResource(Res.string.trello_error_card_labels_not_array)
    com.vabotham.shared.data.TrelloImportError.CardLabelsNotStrings -> stringResource(Res.string.trello_error_card_labels_not_strings)
    com.vabotham.shared.data.TrelloImportError.CardDueReminderInvalid -> stringResource(Res.string.trello_error_card_due_reminder_invalid)
    com.vabotham.shared.data.TrelloImportError.TooManyCards -> stringResource(Res.string.trello_error_card_limit)
}

@Composable
fun localizedUiMessage(message: UiMessage): String = when (message) {
    is UiMessage.Error -> localizedClientError(message.code)
    is UiMessage.Resource -> localizedUiResource(message)
}

@Composable
private fun localizedUiResource(message: UiMessage.Resource): String {
    if (message.key == UiMessageKey.FocusSessionsSynced) {
        val count = (message.args.firstOrNull() as? UiArg.Count)?.value ?: 0
        return pluralStringResource(Res.plurals.focus_sessions_synced, count, count)
    }
    val resolvedArgs: List<Any> = message.args.map { arg ->
        when (arg) {
            is UiArg.Text -> arg.value
            is UiArg.Number -> arg.value
            is UiArg.Count -> arg.value
            is UiArg.Timestamp -> formatLocalDateTimeAmPm(arg.utcIso)
            is UiArg.RepeatRule -> repeatRuleLabel(arg.value)
            is UiArg.Message -> localizedUiMessage(arg.value)
        }
    }
    val resource: StringResource = when (message.key) {
        UiMessageKey.OfflineEditingDisabled -> Res.string.toast_offline_readonly
        UiMessageKey.FocusSavedOffline -> Res.string.toast_focus_saved_offline
        UiMessageKey.FocusSaved -> Res.string.toast_focus_saved
        UiMessageKey.FocusQueued -> Res.string.toast_focus_queued
        UiMessageKey.FocusSessionsSynced -> error("FocusSessionsSynced handled above")
        UiMessageKey.BoardNotCached -> Res.string.toast_board_not_cached
        UiMessageKey.AgendaNotCached -> Res.string.toast_agenda_not_cached
        UiMessageKey.Undone -> Res.string.toast_undone
        UiMessageKey.Redone -> Res.string.toast_redone
        UiMessageKey.BoardCreated -> Res.string.toast_board_created
        UiMessageKey.BoardImported -> Res.string.toast_board_imported
        UiMessageKey.BoardUpdated -> Res.string.toast_board_updated
        UiMessageKey.BoardDeleted -> Res.string.toast_board_deleted
        UiMessageKey.LaneCreated -> Res.string.toast_lane_created
        UiMessageKey.LaneUpdated -> Res.string.toast_lane_updated
        UiMessageKey.LaneReordered -> Res.string.toast_lane_reordered
        UiMessageKey.LaneDeleted -> Res.string.toast_lane_deleted
        UiMessageKey.CardCreated -> Res.string.toast_card_created
        UiMessageKey.CardCreatedPartial -> Res.string.toast_card_created_partial
        UiMessageKey.CardSaved -> Res.string.toast_card_saved
        UiMessageKey.MovedToLane -> Res.string.toast_moved_to_lane
        UiMessageKey.CardMoved -> Res.string.toast_card_moved
        UiMessageKey.CardArchived -> Res.string.toast_card_archived
        UiMessageKey.CardRestored -> Res.string.toast_card_restored
        UiMessageKey.CachedArchiveShown -> Res.string.toast_archive_cached
        UiMessageKey.CachedArchivePagesOnly -> Res.string.toast_archive_pages_offline
        UiMessageKey.ArchiveNotCached -> Res.string.toast_archive_not_cached
        UiMessageKey.CardDeleted -> Res.string.toast_card_deleted
        UiMessageKey.ReminderSnoozed -> Res.string.toast_reminder_snoozed
        UiMessageKey.NextReminderAt -> Res.string.toast_reminder_next
        UiMessageKey.ReminderDismissed -> Res.string.toast_reminder_dismissed
        UiMessageKey.ReminderDeleted -> Res.string.toast_reminder_deleted
        UiMessageKey.ReminderSet -> Res.string.toast_reminder_set
        UiMessageKey.ReminderRepeatingSet -> Res.string.toast_reminder_repeating_set
        UiMessageKey.FocusStarted -> Res.string.toast_focus_started
        UiMessageKey.FocusStartedInApp -> Res.string.toast_focus_started_in_app
        UiMessageKey.FocusResumedInApp -> Res.string.toast_focus_resumed_in_app
        UiMessageKey.FocusShortDiscarded -> Res.string.toast_focus_short_discarded
        UiMessageKey.FocusShortCannotSave -> Res.string.toast_focus_short_cannot_save
        UiMessageKey.FocusTimerResumed -> Res.string.toast_focus_timer_resumed
        UiMessageKey.FocusSessionComplete -> Res.string.toast_focus_session_complete
        UiMessageKey.CachedFocusHistoryOnly -> Res.string.toast_focus_history_cached
        UiMessageKey.FocusSessionDeleted -> Res.string.toast_focus_session_deleted
        UiMessageKey.FeedbackRequiresConnection -> Res.string.toast_feedback_offline
        UiMessageKey.FeedbackSent -> Res.string.toast_feedback_sent
        UiMessageKey.UndoDeleteBoard -> Res.string.undo_label_delete_board
        UiMessageKey.UndoMoveLane -> Res.string.undo_label_move_lane
        UiMessageKey.UndoReorderLane -> Res.string.undo_label_reorder_lane
        UiMessageKey.UndoDeleteLane -> Res.string.undo_label_delete_lane
        UiMessageKey.UndoMoveCard -> Res.string.undo_label_move_card
        UiMessageKey.UndoDeleteCard -> Res.string.undo_label_delete_card
        UiMessageKey.AuthSessionExpired -> Res.string.auth_session_expired
        UiMessageKey.AuthNotConfigured -> Res.string.auth_not_configured
        UiMessageKey.AuthKeyringUnavailable -> Res.string.auth_keyring_unavailable
        UiMessageKey.AuthKeyringUnavailableLinux -> Res.string.auth_keyring_unavailable_linux
        UiMessageKey.AuthUriHandlerUnavailable -> Res.string.auth_uri_handler_unavailable
        UiMessageKey.AuthSessionNotStarted -> Res.string.auth_session_not_started
        UiMessageKey.AuthInvalidCallback -> Res.string.auth_invalid_callback
        UiMessageKey.AuthStateMismatch -> Res.string.auth_state_mismatch
        UiMessageKey.AuthOauthError -> Res.string.auth_oauth_error
        UiMessageKey.AuthOauthErrorDescription -> Res.string.auth_oauth_error_description
        UiMessageKey.AuthCallbackMissingCode -> Res.string.auth_callback_missing_code
        UiMessageKey.AuthTokenRequestFailed -> Res.string.auth_token_request_failed
        UiMessageKey.AuthInvalidTokenResponse -> Res.string.auth_invalid_token_response
        UiMessageKey.AuthTokenMissingJwt -> Res.string.auth_token_missing_jwt
        UiMessageKey.AuthNetworkError -> Res.string.auth_network_error
    }
    return if (resolvedArgs.isEmpty()) stringResource(resource)
    else stringResource(resource, *resolvedArgs.toTypedArray())
}

package com.vabotham.shared.state

import com.vabotham.core.KntException
import com.vabotham.core.ReminderRepeat

/** Typed argument for a localized UI message, resolved against Compose resources at render time. */
sealed interface UiArg {
    data class Text(val value: String) : UiArg
    data class Number(val value: Int) : UiArg
    data class Count(val value: Int) : UiArg
    data class Timestamp(val utcIso: String) : UiArg
    data class RepeatRule(val value: ReminderRepeat) : UiArg
    data class Message(val value: UiMessage) : UiArg
}

/** User-facing message stored as a resource key or machine error code; never raw English prose. */
sealed interface UiMessage {
    data class Resource(val key: UiMessageKey, val args: List<UiArg> = emptyList()) : UiMessage
    data class Error(val code: String) : UiMessage
}

enum class UiMessageKey {
    OfflineEditingDisabled,
    FocusSavedOffline,
    FocusSaved,
    FocusQueued,
    FocusSessionsSynced,
    BoardNotCached,
    AgendaNotCached,
    Undone,
    Redone,
    BoardCreated,
    BoardImported,
    BoardUpdated,
    BoardDeleted,
    LaneCreated,
    LaneUpdated,
    LaneReordered,
    LaneDeleted,
    CardCreated,
    CardCreatedPartial,
    CardSaved,
    MovedToLane,
    CardMoved,
    CardArchived,
    CardRestored,
    CachedArchiveShown,
    CachedArchivePagesOnly,
    ArchiveNotCached,
    CardDeleted,
    ReminderSnoozed,
    NextReminderAt,
    ReminderDismissed,
    ReminderDeleted,
    ReminderSet,
    ReminderRepeatingSet,
    FocusStarted,
    FocusStartedInApp,
    FocusResumedInApp,
    FocusShortDiscarded,
    FocusShortCannotSave,
    FocusTimerResumed,
    FocusSessionComplete,
    CachedFocusHistoryOnly,
    FocusSessionDeleted,
    FeedbackRequiresConnection,
    FeedbackSent,
    UndoDeleteBoard,
    UndoMoveLane,
    UndoReorderLane,
    UndoDeleteLane,
    UndoMoveCard,
    UndoDeleteCard,
    AuthSessionExpired,
    AuthNotConfigured,
    AuthKeyringUnavailable,
    AuthKeyringUnavailableLinux,
    AuthUriHandlerUnavailable,
    AuthSessionNotStarted,
    AuthInvalidCallback,
    AuthStateMismatch,
    AuthOauthError,
    AuthOauthErrorDescription,
    AuthCallbackMissingCode,
    AuthTokenRequestFailed,
    AuthInvalidTokenResponse,
    AuthTokenMissingJwt,
    AuthNetworkError,
}

fun uiMessage(key: UiMessageKey, vararg args: UiArg): UiMessage = UiMessage.Resource(key, args.toList())

fun Throwable.toUiMessage(): UiMessage =
    if (this is KntException) UiMessage.Error(code) else UiMessage.Error("unknown")

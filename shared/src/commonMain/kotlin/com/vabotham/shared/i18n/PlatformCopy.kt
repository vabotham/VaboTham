package com.vabotham.shared.i18n

import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.getString

data class StartupWarningCopy(
    val title: String,
    val body: String,
)

suspend fun loadInstanceUnresponsiveCopy(): StartupWarningCopy = StartupWarningCopy(
    title = getString(Res.string.instance_unresponsive_title),
    body = getString(Res.string.instance_unresponsive_body),
)

data class FilePickerCopy(
    val trelloDialogTitle: String,
    val trelloFilterName: String,
    val exportDialogTitle: String,
    val exportFilterName: String,
)

suspend fun loadFilePickerCopy(): FilePickerCopy = FilePickerCopy(
    trelloDialogTitle = getString(Res.string.file_picker_trello_title),
    trelloFilterName = getString(Res.string.file_picker_trello_filter),
    exportDialogTitle = getString(Res.string.file_picker_export_title),
    exportFilterName = getString(Res.string.file_picker_export_filter),
)

data class TrayCopy(
    val appName: String,
    val show: String,
    val agenda: String,
    val agendaCountTemplate: String,
    val focusTimeTemplate: String,
    val focusPause: String,
    val focusResume: String,
    val quit: String,
    val runningHintTitle: String,
    val runningHintBody: String,
) {
    fun agendaLabel(count: Int): String =
        if (count > 0) agendaCountTemplate.replace("%1\$d", count.toString()) else agenda

    fun focusLabel(mmss: String): String =
        focusTimeTemplate.replace("%1\$s", mmss)
}

suspend fun loadTrayCopy(): TrayCopy = TrayCopy(
    appName = getString(Res.string.app_name),
    show = getString(Res.string.tray_show),
    agenda = getString(Res.string.tray_agenda),
    agendaCountTemplate = getString(Res.string.tray_agenda_count),
    focusTimeTemplate = getString(Res.string.tray_focus_time),
    focusPause = getString(Res.string.tray_focus_pause),
    focusResume = getString(Res.string.tray_focus_resume),
    quit = getString(Res.string.tray_quit),
    runningHintTitle = getString(Res.string.tray_running_hint_title),
    runningHintBody = getString(Res.string.tray_running_hint_body),
)

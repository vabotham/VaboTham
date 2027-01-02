package com.vabotham.shared

import com.vabotham.shared.i18n.loadAppNotificationCopy
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.getString
import com.vabotham.core.Reminder
import com.vabotham.shared.i18n.loadFilePickerCopy
import com.vabotham.shared.platform.DesktopPlatformHooks
import com.vabotham.shared.ui.components.ClientErrorKey
import com.vabotham.shared.ui.components.mapClientErrorCode
import com.vabotham.shared.ui.components.previewMarkdownA11yLabels
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class I18nResourcesDesktopTest {
    @Test
    fun loadsEnglishNotificationAndPickerCopy() = runBlocking {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val copy = loadAppNotificationCopy()
            assertEquals("VaboTham", copy.appName)
            assertEquals("Reminder due now", copy.reminderDueNow)
            assertEquals("Task due now", copy.cardDueNow)
            assertEquals("Focus session complete", copy.focusSessionComplete)
            assertTrue(copy.focusOngoingFormat.contains("%1\$s"))
            assertEquals("Snooze 10 min", copy.reminderSnooze10Min)
            assertEquals("Done until next time", copy.reminderDoneNext)
            assertEquals("Dismiss", copy.reminderDismiss)
            val picker = loadFilePickerCopy()
            assertEquals("Choose a Trello export", picker.trelloDialogTitle)
            assertTrue(picker.trelloFilterName.contains("Trello"))
            assertTrue(picker.exportDialogTitle.isNotBlank())
            assertTrue(picker.exportFilterName.contains("VaboTham"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun platformKeyringAndStartupWarningCopy() = runBlocking {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val keyring = getString(Res.string.auth_keyring_unavailable)
            assertTrue(keyring.contains("credential manager"))
            assertTrue(!Regex("\\bsecret-tool\\b").containsMatchIn(keyring), "keyring copy must not mention the secret-tool binary")
            for (linuxOnly in listOf("Linux", "Debian", "Ubuntu", "Arch", "Fedora", "libsecret")) {
                assertTrue(!keyring.contains(linuxOnly, ignoreCase = true), "shared keyring copy must not mention '$linuxOnly'")
            }
            val linuxKeyring = getString(Res.string.auth_keyring_unavailable_linux)
            assertTrue(linuxKeyring.contains("libsecret-tools") && linuxKeyring.contains("libsecret"))
            assertTrue(linuxKeyring.contains("Debian/Ubuntu") && linuxKeyring.contains("Arch/Fedora"))
            assertTrue(getString(Res.string.auth_uri_handler_unavailable).contains("vabotham://"))
            assertEquals("VaboTham is already running", getString(Res.string.instance_unresponsive_title))
            assertTrue(getString(Res.string.instance_unresponsive_body).contains("not responding"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun desktopHooksResolveNotificationCopyOutsideComposition() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val calls = mutableListOf<Triple<String, String, Boolean>>()
            val hooks = DesktopPlatformHooks(notificationsEnabled = { true }) { title, body, critical -> calls += Triple(title, body, critical) }
            hooks.onReminderDue(
                Reminder(
                    id = "r1",
                    cardId = "c1",
                    triggerAt = "2026-12-25T10:00:00Z",
                    createdAt = "2026-12-25T09:00:00Z",
                    updatedAt = "2026-12-25T09:00:00Z",
                ),
            )
            hooks.onCardDue("", "c1", "b1")
            hooks.onFocusComplete("")
            assertEquals(Triple("Task reminder", "Reminder due now", true), calls[0])
            assertEquals(Triple("VaboTham", "Task due now", true), calls[1])
            assertEquals(Triple("Focus session", "Focus session complete", true), calls[2])
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun desktopHooksSuppressNotificationsWhenDisabled() {
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        val hooks = DesktopPlatformHooks(notificationsEnabled = { false }) { title, body, critical ->
            calls += Triple(title, body, critical)
        }
        hooks.onReminderDue(
            Reminder(
                id = "r1",
                cardId = "c1",
                triggerAt = "2026-12-25T10:00:00Z",
                createdAt = "2026-12-25T09:00:00Z",
                updatedAt = "2026-12-25T09:00:00Z",
            ),
        )
        hooks.onCardDue("Card", "c1", "b1")
        hooks.onFocusComplete("Card")
        assertTrue(calls.isEmpty())
    }
    @Test
    fun resolvesPackagedStringsForEveryTranslatedLocale() = runBlocking {
        val previous = Locale.getDefault()
        val expected = listOf(
            "es" to "Configuración",
            "zh-CN" to "设置",
            "hi" to "सेटिंग्स",
            "fr" to "Paramètres",
            "pt-BR" to "Configurações",
            "th" to "การตั้งค่า",
            "bn" to "সেটিংস",
            "ja" to "設定",
        )
        try {
            expected.forEach { (tag, title) ->
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(title, getString(Res.string.settings_title), "locale $tag")
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun localizedMarkdownA11yLabelsUseActiveLocale() = runBlocking {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es"))
            val labels = previewMarkdownA11yLabels(
                blockquote = getString(Res.string.ui_quote),
                codeBlock = getString(Res.string.markdown_code_block_label),
                copyCode = getString(Res.string.markdown_copy_code_label),
                alert = getString(Res.string.markdown_alert_label),
            )
            assertEquals("Cita", labels.blockquote)
            assertEquals("Bloque de código", labels.codeBlock)
            assertEquals("Bloque de código", labels.codeBlockWithLanguage("kotlin"))
            assertEquals("Bloque de código", labels.codeLanguage("kotlin"))
            assertEquals("Bloque de código", labels.codeFallbackLanguage)
            assertEquals("Copiar código", labels.copyCode)
            assertEquals("Alerta", labels.alert("warning"))
            assertTrue(!labels.codeBlock.contains("Code block"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun mapsAccountDeleteErrorCodesAndChecksBrandCopy() = runBlocking {
        assertEquals(ClientErrorKey.ClerkDeleteUnavailable, mapClientErrorCode("clerk_delete_unavailable").key)
        assertEquals(ClientErrorKey.AccountDeleteIncomplete, mapClientErrorCode("account_delete_incomplete").key)
        assertEquals(ClientErrorKey.AccountDeleteFailed, mapClientErrorCode("account_delete_failed").key)
        assertEquals(ClientErrorKey.Internal, mapClientErrorCode("upstream_error").key)

        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("Every task, clearly organized.", getString(Res.string.onboarding_tagline))
            val body = getString(Res.string.onboarding_body)
            assertTrue(!body.contains("12-hour", ignoreCase = true), "onboarding_body should not mention 12-hour time")
            assertTrue(getString(Res.string.err_account_delete_partial).contains("deleted", ignoreCase = true))
            assertTrue(getString(Res.string.err_account_delete_failed).contains("Nothing was deleted", ignoreCase = true))
            assertTrue(getString(Res.string.err_clerk_delete_unavailable).contains("unavailable", ignoreCase = true))
        } finally {
            Locale.setDefault(previous)
        }
    }

}

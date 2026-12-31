package com.vabotham.shared

import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.diagnostics.DiagnosticsPersisted
import com.vabotham.core.TelemetryErrorEvent
import com.vabotham.shared.diagnostics.migrateDiagnosticsConsent
import com.vabotham.shared.diagnostics.bindDiagnosticsOwner
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticsConsentTest {
    @Test
    fun diagnosticsDefaultsToOptInDisabled() {
        assertFalse(DiagnosticsPersisted().enabled)
        assertFalse(ClientDiagnostics.enabled.value)
        val event = TelemetryErrorEvent(
            platform = "linux",
            appVersion = "0.1.0",
            severity = "error",
            occurredAtUtc = "2026-01-01T00:00:00Z",
        )
        val migrated = migrateDiagnosticsConsent(
            DiagnosticsPersisted(enabled = true, consentVersion = 0, pending = listOf(event)),
        )
        assertFalse(migrated.enabled)
        assertEquals(1, migrated.consentVersion)
        assertTrue(migrated.pending.isEmpty())
        val optedIn = migrateDiagnosticsConsent(DiagnosticsPersisted(enabled = true, consentVersion = 1))
        assertTrue(optedIn.enabled)
    }

    @Test
    fun crashConsentDoesNotCarryAcrossAccountOwnerChange() {
        val ownerA = DiagnosticsPersisted(enabled = true, ownerHash = "a", consentVersion = 1)
        assertTrue(bindDiagnosticsOwner(ownerA, "a").enabled)
        val ownerB = bindDiagnosticsOwner(ownerA, "b")
        assertFalse(ownerB.enabled)
        assertEquals("b", ownerB.ownerHash)
        assertTrue(ownerB.pending.isEmpty())
    }
}

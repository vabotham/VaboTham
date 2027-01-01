package com.vabotham.shared.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SecretStoreTest {
    @Test
    fun defaultSecretStoreSelectsOsImplementation() {
        assertSame(SecretToolStore, defaultSecretStore(DesktopOs.Linux))
        assertSame(WindowsCredentialStore, defaultSecretStore(DesktopOs.Windows))
    }

    @Test
    fun windowsCredentialNamingAndSizeLimit() {
        assertEquals("vabotham:access_token", WindowsCredentialStore.targetName("access_token"))
        assertEquals(2560, WindowsCredentialStore.MAX_CREDENTIAL_BLOB_BYTES)
        assertNotNull(WindowsCredentialStore.encodeValue("a".repeat(2560)))
        assertNull(WindowsCredentialStore.encodeValue("a".repeat(2561)))
        assertNotNull(WindowsCredentialStore.encodeValue("é".repeat(1280)))
        assertNull(WindowsCredentialStore.encodeValue("é".repeat(1281)))
    }

    @Test
    fun inMemorySecretStoreDistinguishesFoundAndMissing() {
        val store = InMemorySecretStore()
        assertIs<SecretReadResult.Missing>(store.read("access_token"))
        assertTrue(store.store("access_token", "token-value"))
        val found = store.read("access_token")
        assertIs<SecretReadResult.Found>(found)
        assertEquals("token-value", found.value)
        assertTrue(store.clear("access_token"))
        assertIs<SecretReadResult.Missing>(store.read("access_token"))
    }

    @Test
    fun windowsCredentialManagerRoundTripOnWindows() {
        if (DesktopOs.detect() != DesktopOs.Windows) return
        val key = "ci-test-${System.nanoTime()}"
        val store = WindowsCredentialStore
        try {
            assertTrue(store.isAvailable(), "Windows Credential Manager probe should be available")
            assertIs<SecretReadResult.Missing>(store.read(key))
            val value = "value-" + "x".repeat(2000)
            assertTrue(store.store(key, value))
            val read = store.read(key)
            assertIs<SecretReadResult.Found>(read)
            assertEquals(value, read.value)
            assertFalse(store.store(key, "x".repeat(2561)), "Oversized blob must fail without truncation")
            assertTrue(store.clear(key))
            assertTrue(store.clear(key), "clear is idempotent for missing credentials")
            assertIs<SecretReadResult.Missing>(store.read(key))
        } finally {
            store.clear(key)
        }
    }

    @Test
    fun secretToolReadDistinguishesFoundMissingAndUnavailable() {
        fun result(vararg steps: SecretToolCommandResult): SecretReadResult {
            var index = 0
            return readSecretToolResult("access_token") { _, _ ->
                steps.getOrElse(index++) { SecretToolCommandResult.Completed(1, "") }
            }
        }
        val found = result(SecretToolCommandResult.Completed(0, "schema-token"))
        assertIs<SecretReadResult.Found>(found)
        assertEquals("schema-token", found.value)

        val legacy = result(
            SecretToolCommandResult.Completed(1, ""),
            SecretToolCommandResult.Completed(0, "legacy-token"),
        )
        assertIs<SecretReadResult.Found>(legacy)
        assertEquals("legacy-token", legacy.value)

        assertIs<SecretReadResult.Missing>(
            result(
                SecretToolCommandResult.Completed(1, ""),
                SecretToolCommandResult.Completed(1, ""),
            ),
        )
        assertIs<SecretReadResult.Unavailable>(result(SecretToolCommandResult.Failed))
        assertIs<SecretReadResult.Unavailable>(
            result(
                SecretToolCommandResult.Completed(1, ""),
                SecretToolCommandResult.Failed,
            ),
        )
        assertIs<SecretReadResult.Unavailable>(
            result(SecretToolCommandResult.Completed(2, "dbus error")),
        )
        assertIs<SecretReadResult.Unavailable>(
            result(
                SecretToolCommandResult.Completed(1, ""),
                SecretToolCommandResult.Completed(2, "error"),
            ),
        )
        assertIs<SecretReadResult.Unavailable>(
            result(SecretToolCommandResult.Completed(1, "secret-tool: Could not connect: No such file or directory")),
        )
        assertIs<SecretReadResult.Unavailable>(
            result(
                SecretToolCommandResult.Completed(1, ""),
                SecretToolCommandResult.Completed(1, "secret-tool: Could not connect"),
            ),
        )
    }

    @Test
    fun secretToolClearIsIdempotentAndChecksLegacyResult() {
        fun clear(vararg results: SecretToolCommandResult): Boolean {
            var index = 0
            return clearSecretToolResult("access_token") { _, _ ->
                results.getOrElse(index++) { SecretToolCommandResult.Completed(1, "") }
            }
        }
        assertTrue(clear(SecretToolCommandResult.Completed(0, ""), SecretToolCommandResult.Completed(0, "")))
        assertTrue(clear(SecretToolCommandResult.Completed(1, ""), SecretToolCommandResult.Completed(1, "")))
        assertTrue(clear(SecretToolCommandResult.Completed(0, ""), SecretToolCommandResult.Completed(1, "")))
        assertFalse(clear(SecretToolCommandResult.Completed(0, ""), SecretToolCommandResult.Completed(2, "error")))
        assertFalse(clear(SecretToolCommandResult.Failed, SecretToolCommandResult.Completed(0, "")))
        assertFalse(clear(SecretToolCommandResult.Completed(0, ""), SecretToolCommandResult.Failed))
        assertFalse(
            clear(
                SecretToolCommandResult.Completed(1, "secret-tool: Could not connect: No such file or directory"),
                SecretToolCommandResult.Completed(1, "secret-tool: Could not connect: No such file or directory"),
            ),
        )
        assertFalse(
            clear(
                SecretToolCommandResult.Completed(0, ""),
                SecretToolCommandResult.Completed(1, "secret-tool: Could not connect"),
            ),
        )
    }
}
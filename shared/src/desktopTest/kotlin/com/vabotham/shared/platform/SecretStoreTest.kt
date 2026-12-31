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
}

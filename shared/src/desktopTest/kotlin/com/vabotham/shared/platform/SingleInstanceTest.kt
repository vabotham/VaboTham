package com.vabotham.shared.platform

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SingleInstanceTest {
    @Test
    fun emptyRelaunchForwardsShowCommandAndDeepLinkForwardsPayload() {
        val dir = Files.createTempDirectory("vabotham-single").toFile()
        val env = mapOf("XDG_RUNTIME_DIR" to dir.absolutePath)
        val instance = SingleInstance(env)
        val received = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        val server = instance.listen { msg ->
            received.set(msg)
            latch.countDown()
        }
        try {
            assertTrue(server != null)
            assertTrue(instance.tryForward(null))
            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals(SingleInstance.SHOW_COMMAND, received.get())

            val linkLatch = CountDownLatch(1)
            val linkRef = AtomicReference<String?>(null)
            server.close()
            val server2 = instance.listen { msg ->
                linkRef.set(msg)
                linkLatch.countDown()
            }
            try {
                val url = "vabotham://auth/callback?code=abc"
                assertTrue(instance.tryForward(url))
                assertTrue(linkLatch.await(2, TimeUnit.SECONDS))
                assertEquals(url, linkRef.get())
            } finally {
                server2?.close()
            }
        } finally {
            server?.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun socketUsesOwnerOnlyPermissionsAndRejectsDisallowedMessages() {
        val dir = Files.createTempDirectory("vabotham-single-perm").toFile()
        val env = mapOf("XDG_RUNTIME_DIR" to dir.absolutePath)
        val instance = SingleInstance(env)
        val seen = AtomicReference<String?>(null)
        val received = CountDownLatch(1)
        val server = instance.listen { msg ->
            seen.set(msg)
            received.countDown()
        }
        try {
            assertTrue(server != null)
            val dirPerms = Files.getPosixFilePermissions(instance.socketPath.parentFile.toPath())
            val sockPerms = Files.getPosixFilePermissions(instance.socketPath.toPath())
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                ),
                dirPerms,
            )
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                ),
                sockPerms,
            )
            assertFalse(SingleInstance.isAllowedMessage("http://evil.example/cb"))
            assertFalse(SingleInstance.isAllowedMessage("vabotham://auth\n/evil"))
            assertFalse(SingleInstance.isAllowedMessage("vabotham://auth/" + "a".repeat(4096)))
            // Disallowed/oversized payloads forward SHOW_COMMAND so the primary instance is never replaced.
            assertTrue(instance.tryForward("vabotham://auth/" + "a".repeat(4096)))
            assertTrue(received.await(2, TimeUnit.SECONDS))
            assertEquals(SingleInstance.SHOW_COMMAND, seen.get())
        } finally {
            server?.close()
            dir.deleteRecursively()
        }
    }
}

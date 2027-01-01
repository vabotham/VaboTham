package com.vabotham.shared.platform

import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SingleInstanceTest {
    @Test
    fun emptyRelaunchForwardsShowCommandAndDeepLinkForwardsPayload() {
        if (DesktopOs.detect() != DesktopOs.Linux) return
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
        if (DesktopOs.detect() != DesktopOs.Linux) return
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

    private fun windowsEnv(dir: File) = mapOf(
        "LOCALAPPDATA" to dir.absolutePath,
        "APPDATA" to dir.absolutePath,
    )

    @Test
    fun windowsPrimaryForwardsDeepLinksOverLoopbackAndRejectsInvalidToken() {
        val dir = Files.createTempDirectory("vabotham-win-single").toFile()
        val env = windowsEnv(dir)
        val primary = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 500)
        val received = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        val server = primary.listen { msg ->
            received.set(msg)
            latch.countDown()
        }
        try {
            assertTrue(server != null)
            assertEquals(SingleInstanceOutcome.Primary, primary.launch(null))
            val secondary = SingleInstance(env = env, os = DesktopOs.Windows)
            val url = "vabotham://auth/callback?code=win"
            assertEquals(SingleInstanceOutcome.Forwarded, secondary.launch(url))
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals(url, received.get())

            // Wrong token is silently dropped and never forwards SHOW_COMMAND.
            val stateFile = DesktopPaths(os = DesktopOs.Windows, env = env).singleInstanceStateFile
            val stateValues = stateFile.readLines().associate {
                val idx = it.indexOf('=')
                it.substring(0, idx) to it.substring(idx + 1)
            }
            val port = stateValues.getValue("port").toInt()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 1000)
                socket.getOutputStream().write("wrong-token\n${SingleInstance.SHOW_COMMAND}\n".toByteArray())
            }
            Thread.sleep(200)
            assertEquals(url, received.get())

            // Valid token with disallowed/oversized message falls back to SHOW_COMMAND.
            val showLatch = CountDownLatch(1)
            val showRef = AtomicReference<String?>(null)
            server.close()
            val primary2 = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 500)
            val server2 = primary2.listen {
                showRef.set(it)
                showLatch.countDown()
            }
            try {
                val secondary2 = SingleInstance(env = env, os = DesktopOs.Windows)
                assertEquals(SingleInstanceOutcome.Forwarded, secondary2.launch("vabotham://auth/" + "a".repeat(5000)))
                assertTrue(showLatch.await(3, TimeUnit.SECONDS))
                assertEquals(SingleInstance.SHOW_COMMAND, showRef.get())
            } finally {
                server2?.close()
                primary2.cleanup()
            }
        } finally {
            server?.close()
            primary.cleanup()
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsUnresponsivePrimaryReportsDedicatedOutcome() {
        val dir = Files.createTempDirectory("vabotham-win-single-unresponsive").toFile()
        val env = windowsEnv(dir)
        val holder = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 150)
        try {
            assertEquals(SingleInstanceOutcome.Primary, holder.launch(null))
            // Lock is held but no state/listener exists yet: secondary must not become Primary.
            val secondary = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 150)
            assertIs<SingleInstanceOutcome.ExistingInstanceUnresponsive>(secondary.launch("vabotham://auth/callback?code=x"))
        } finally {
            holder.cleanup()
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsCloseReleasesLockAndCleansState() {
        val dir = Files.createTempDirectory("vabotham-win-single-clean").toFile()
        val env = windowsEnv(dir)
        val instance = SingleInstance(env = env, os = DesktopOs.Windows)
        try {
            val server = instance.listen {}
            assertTrue(server != null)
            val paths = DesktopPaths(os = DesktopOs.Windows, env = env)
            assertTrue(paths.singleInstanceStateFile.isFile)
            server.close()
            assertFalse(paths.singleInstanceStateFile.exists())
            val next = SingleInstance(env = env, os = DesktopOs.Windows)
            assertEquals(SingleInstanceOutcome.Primary, next.launch(null))
            next.cleanup()
        } finally {
            instance.cleanup()
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsCorruptStateReportsUnresponsivePrimary() {
        val dir = Files.createTempDirectory("vabotham-win-single-corrupt").toFile()
        val env = windowsEnv(dir)
        val holder = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 150)
        try {
            assertEquals(SingleInstanceOutcome.Primary, holder.launch(null))
            val stateFile = DesktopPaths(os = DesktopOs.Windows, env = env).singleInstanceStateFile
            stateFile.parentFile.mkdirs()
            stateFile.writeText("not-a-valid-state\n")
            val secondary = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 150)
            assertIs<SingleInstanceOutcome.ExistingInstanceUnresponsive>(secondary.launch("vabotham://auth/callback?code=x"))
        } finally {
            holder.cleanup()
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsConnectionCapRejectsExcessClients() {
        val dir = Files.createTempDirectory("vabotham-win-single-cap").toFile()
        val env = windowsEnv(dir)
        val primary = SingleInstance(env = env, os = DesktopOs.Windows, stateRetryTimeoutMs = 500)
        val server = primary.listen {}
        val sockets = mutableListOf<Socket>()
        try {
            assertTrue(server != null)
            val stateFile = DesktopPaths(os = DesktopOs.Windows, env = env).singleInstanceStateFile
            val stateValues = stateFile.readLines().associate {
                val idx = it.indexOf('=')
                it.substring(0, idx) to it.substring(idx + 1)
            }
            val port = stateValues.getValue("port").toInt()
            repeat(SingleInstance.MAX_CONNECTIONS) {
                sockets += Socket().apply { connect(InetSocketAddress("127.0.0.1", port), 1000) }
            }
            Thread.sleep(150)
            Socket().use { excess ->
                excess.connect(InetSocketAddress("127.0.0.1", port), 1000)
                excess.soTimeout = 2000
                val read = try { excess.getInputStream().read() } catch (_: Exception) { -1 }
                assertEquals(-1, read, "excess connection should be closed by server")
            }
            sockets.forEach { try { it.close() } catch (_: Exception) {} }
            sockets.clear()
            Thread.sleep(200)
            val secondary = SingleInstance(env = env, os = DesktopOs.Windows)
            assertEquals(SingleInstanceOutcome.Forwarded, secondary.launch("vabotham://auth/callback?code=cap"))
        } finally {
            sockets.forEach { try { it.close() } catch (_: Exception) {} }
            server?.close()
            primary.cleanup()
            dir.deleteRecursively()
        }
    }

    @Test
    fun windowsDetectsRunningPrimaryForCleanupRefusal() {
        val dir = Files.createTempDirectory("vabotham-win-single-probe").toFile()
        val env = windowsEnv(dir)
        val primary = SingleInstance(env = env, os = DesktopOs.Windows)
        val server = primary.listen {}
        try {
            assertTrue(server != null)
            val probe = SingleInstance(env = env, os = DesktopOs.Windows)
            assertTrue(probe.isAnotherInstanceRunning())
            assertEquals(null, probe.withPrimaryLock { "should-not-run" })
            server.close()
            assertFalse(SingleInstance(env = env, os = DesktopOs.Windows).isAnotherInstanceRunning())
            assertEquals("ran", SingleInstance(env = env, os = DesktopOs.Windows).withPrimaryLock { "ran" })
        } finally {
            server?.close()
            primary.cleanup()
            dir.deleteRecursively()
        }
    }
}
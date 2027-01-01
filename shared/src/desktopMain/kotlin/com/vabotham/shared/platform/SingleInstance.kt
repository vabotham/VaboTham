package com.vabotham.shared.platform

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import java.util.EnumSet
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

sealed interface SingleInstanceOutcome {
    data object Primary : SingleInstanceOutcome
    data object Forwarded : SingleInstanceOutcome
    data object ExistingInstanceUnresponsive : SingleInstanceOutcome
}

interface SingleInstanceServer : Closeable {
    override fun close()
}

/**
 * Single-instance forwarding. Linux preserves the existing Unix-domain socket behavior; Windows
 * uses a lock file plus loopback TCP with a per-launch bearer token.
 */
class SingleInstance(
    private val env: Map<String, String> = System.getenv(),
    private val os: DesktopOs = DesktopOs.detect(),
    userHome: String = System.getProperty("user.home", ""),
    private val stateRetryTimeoutMs: Long = 2000L,
    private val connectTimeoutMs: Int = 500,
) {
    companion object {
        const val SHOW_COMMAND = "__show__"
        private const val MAX_MESSAGE_BYTES = 4096
        private const val MAX_STATE_BYTES = 1024
        internal const val MAX_CONNECTIONS = 8
        private val OWNER_DIR_PERMS = setOf(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE,
        )
        private val OWNER_FILE_PERMS = setOf(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
        )

        private fun setPosixPerms(file: File, perms: Set<PosixFilePermission>) {
            try {
                Files.setPosixFilePermissions(file.toPath(), perms)
            } catch (_: UnsupportedOperationException) {
            } catch (_: Exception) {
            }
        }

        internal fun isAllowedMessage(msg: String): Boolean {
            if (msg == SHOW_COMMAND) return true
            if (!msg.startsWith("vabotham://")) return false
            if (msg.any { it.code < 0x20 || it.code == 0x7F }) return false
            return msg.toByteArray(Charsets.UTF_8).size <= MAX_MESSAGE_BYTES
        }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            val ab = a.toByteArray(Charsets.UTF_8)
            val bb = b.toByteArray(Charsets.UTF_8)
            if (ab.size != bb.size) return false
            var diff = 0
            for (i in ab.indices) diff = diff or (ab[i].toInt() xor bb[i].toInt())
            return diff == 0
        }
    }

    private val paths = DesktopPaths(os, env, userHome)
    private var lockRaf: RandomAccessFile? = null
    private var lockChannel: java.nio.channels.FileChannel? = null
    private var fileLock: FileLock? = null
    private var windowsLockHeld = false

    val socketPath: File by lazy {
        if (os == DesktopOs.Windows) {
            paths.singleInstanceSocketFile
        } else {
            val dir = paths.runtimeDir
            try {
                Files.createDirectories(dir.toPath(), PosixFilePermissions.asFileAttribute(OWNER_DIR_PERMS))
            } catch (_: Exception) {
                dir.mkdirs()
            }
            setPosixPerms(dir, OWNER_DIR_PERMS)
            paths.singleInstanceSocketFile
        }
    }

    private val windowsLockFile: File get() = paths.singleInstanceLockFile
    private val windowsStateFile: File get() = paths.singleInstanceStateFile

    /** Returns Primary when this process acquired the lock/instance role, otherwise forwards or reports an unresponsive primary. */
    fun launch(payload: String?): SingleInstanceOutcome {
        if (os == DesktopOs.Linux) {
            return if (tryForward(payload)) SingleInstanceOutcome.Forwarded else SingleInstanceOutcome.Primary
        }
        if (tryAcquireWindowsLock()) return SingleInstanceOutcome.Primary
        val deadline = System.nanoTime() + stateRetryTimeoutMs * 1_000_000L
        while (true) {
            if (forwardWindowsOnce(payload)) return SingleInstanceOutcome.Forwarded
            if (System.nanoTime() >= deadline) return SingleInstanceOutcome.ExistingInstanceUnresponsive
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return SingleInstanceOutcome.ExistingInstanceUnresponsive
            }
        }
    }

    fun tryForward(payload: String?): Boolean {
        if (os == DesktopOs.Windows) return forwardWindowsOnce(payload)
        if (!socketPath.exists()) return false
        return try {
            SocketChannel.open(UnixDomainSocketAddress.of(socketPath.toPath())).use { channel ->
                val raw = payload?.trim()?.takeIf { it.isNotEmpty() } ?: SHOW_COMMAND
                // Fall back to SHOW_COMMAND if payload is disallowed or oversized so we still
                // signal the running primary instance instead of returning false and stealing its socket.
                val message = if (isAllowedMessage(raw)) raw else SHOW_COMMAND
                val bytes = message.toByteArray(Charsets.UTF_8) + '\n'.code.toByte()
                val buf = ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) channel.write(buf)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun listen(onMessage: (String) -> Unit): SingleInstanceServer? {
        return if (os == DesktopOs.Windows) listenWindows(onMessage) else listenLinux(onMessage)
    }

    private fun listenLinux(onMessage: (String) -> Unit): SingleInstanceServer? {
        return try {
            socketPath.delete()
            val address = UnixDomainSocketAddress.of(socketPath.toPath())
            val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
            server.bind(address)
            setPosixPerms(socketPath, OWNER_FILE_PERMS)
            thread(isDaemon = true, name = "vabotham-single-instance") {
                while (server.isOpen) {
                    try {
                        val client = server.accept()
                        client.use { ch ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteBuffer.allocate(1024)
                            var overflow = false
                            while (ch.read(buf) > 0) {
                                buf.flip()
                                val remaining = buf.remaining()
                                // Allow up to MAX_MESSAGE_BYTES plus the framing newline added by tryForward.
                                if (out.size() + remaining > MAX_MESSAGE_BYTES + 1) {
                                    overflow = true
                                    break
                                }
                                val chunk = ByteArray(remaining)
                                buf.get(chunk)
                                out.write(chunk)
                                buf.clear()
                            }
                            if (!overflow) {
                                val msg = out.toByteArray().decodeToString().trim()
                                if (msg.isNotEmpty() && isAllowedMessage(msg)) onMessage(msg)
                            }
                        }
                    } catch (_: Exception) {
                        if (!server.isOpen) break
                    }
                }
            }
            object : SingleInstanceServer {
                override fun close() {
                    try { server.close() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryAcquireWindowsLock(): Boolean {
        if (windowsLockHeld) return true
        var raf: RandomAccessFile? = null
        var channel: java.nio.channels.FileChannel? = null
        var lock: FileLock? = null
        return try {
            val dir = paths.runtimeDir
            dir.mkdirs()
            raf = RandomAccessFile(windowsLockFile, "rw")
            channel = raf.channel
            lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            }
            if (lock == null) {
                try { channel.close() } catch (_: Exception) {}
                try { raf.close() } catch (_: Exception) {}
                false
            } else {
                lockRaf = raf
                lockChannel = channel
                fileLock = lock
                windowsLockHeld = true
                try { Files.deleteIfExists(windowsStateFile.toPath()) } catch (_: Exception) {}
                true
            }
        } catch (_: Exception) {
            try { if (lock != null) lock.release() } catch (_: Exception) {}
            try { if (channel != null) channel.close() } catch (_: Exception) {}
            try { if (raf != null) raf.close() } catch (_: Exception) {}
            false
        }
    }

    private fun releaseWindowsLock() {
        if (!windowsLockHeld) return
        windowsLockHeld = false
        try { fileLock?.release() } catch (_: Exception) {}
        try { lockChannel?.close() } catch (_: Exception) {}
        try { lockRaf?.close() } catch (_: Exception) {}
        fileLock = null
        lockChannel = null
        lockRaf = null
    }

    private fun listenWindows(onMessage: (String) -> Unit): SingleInstanceServer? {
        if (!tryAcquireWindowsLock()) return null
        var server: ServerSocketChannel? = null
        return try {
            val channel = ServerSocketChannel.open()
            channel.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
            server = channel
            val port = (channel.localAddress as InetSocketAddress).port
            val token = randomToken()
            if (!writeWindowsState(port, token)) {
                try { channel.close() } catch (_: Exception) {}
                releaseWindowsLock()
                return null
            }
            val closed = AtomicBoolean(false)
            val slots = Semaphore(MAX_CONNECTIONS)
            val executor = Executors.newFixedThreadPool(MAX_CONNECTIONS) { runnable ->
                Thread(runnable, "vabotham-single-instance-conn").apply { isDaemon = true }
            }
            thread(isDaemon = true, name = "vabotham-single-instance") {
                while (!closed.get() && channel.isOpen) {
                    val client = try {
                        channel.accept()
                    } catch (_: Exception) {
                        if (!channel.isOpen || closed.get()) break
                        continue
                    }
                    if (!slots.tryAcquire()) {
                        try { client.close() } catch (_: Exception) {}
                        continue
                    }
                    try {
                        executor.execute {
                            try {
                                handleWindowsClient(client, token, onMessage)
                            } catch (_: Exception) {
                            } finally {
                                try { client.close() } catch (_: Exception) {}
                                slots.release()
                            }
                        }
                    } catch (_: Exception) {
                        try { client.close() } catch (_: Exception) {}
                        slots.release()
                    }
                }
            }
            object : SingleInstanceServer {
                override fun close() {
                    if (!closed.compareAndSet(false, true)) return
                    try { channel.close() } catch (_: Exception) {}
                    executor.shutdownNow()
                    try { Files.deleteIfExists(windowsStateFile.toPath()) } catch (_: Exception) {}
                    releaseWindowsLock()
                }
            }
        } catch (_: Exception) {
            try { server?.close() } catch (_: Exception) {}
            releaseWindowsLock()
            null
        }
    }

    private fun handleWindowsClient(client: SocketChannel, token: String, onMessage: (String) -> Unit) {
        client.configureBlocking(false)
        val selector = Selector.open()
        try {
            client.register(selector, java.nio.channels.SelectionKey.OP_READ)
            val out = ByteArrayOutputStream()
            val maxTotal = MAX_MESSAGE_BYTES + 1024
            val deadline = System.nanoTime() + 1_500_000_000L
            var truncated = false
            var newlineCount = 0
            val readBuffer = ByteBuffer.allocate(1024)
            while (true) {
                val remainingNs = deadline - System.nanoTime()
                if (remainingNs <= 0) break
                val remainingMs = maxOf(1L, remainingNs / 1_000_000L)
                if (selector.select(remainingMs) == 0) break
                val keys = selector.selectedKeys()
                if (keys.isEmpty()) break
                keys.clear()
                readBuffer.clear()
                val read = client.read(readBuffer)
                if (read < 0) break
                if (read == 0) continue
                readBuffer.flip()
                val chunk = ByteArray(readBuffer.remaining())
                readBuffer.get(chunk)
                if (out.size() + chunk.size > maxTotal) {
                    val room = maxTotal - out.size()
                    if (room > 0) out.write(chunk, 0, room)
                    truncated = true
                    break
                }
                out.write(chunk)
                newlineCount += chunk.count { it == '\n'.code.toByte() }
                if (newlineCount >= 2) break
            }
            val raw = out.toByteArray().decodeToString()
            val newline = raw.indexOf('\n')
            if (newline < 0) return
            val receivedToken = raw.substring(0, newline)
            if (!constantTimeEquals(receivedToken, token)) return
            val message = raw.substring(newline + 1).trim()
            if (truncated || !isAllowedMessage(message)) {
                onMessage(SHOW_COMMAND)
            } else {
                onMessage(message)
            }
        } finally {
            try { selector.close() } catch (_: Exception) {}
        }
    }

    private fun randomToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun restrictStateFilePermissions(file: File) {
        if (os == DesktopOs.Linux) {
            try {
                Files.setPosixFilePermissions(file.toPath(), OWNER_FILE_PERMS)
            } catch (_: Exception) {
            }
        }
        try {
            val aclView = Files.getFileAttributeView(file.toPath(), AclFileAttributeView::class.java)
            if (aclView != null) {
                val owner = Files.getOwner(file.toPath())
                val entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
                    .build()
                aclView.acl = listOf(entry)
            }
        } catch (_: Exception) {
        }
    }

    private fun writeWindowsState(port: Int, token: String): Boolean {
        var tmp: File? = null
        return try {
            val dir = paths.runtimeDir
            dir.mkdirs()
            tmp = File.createTempFile("single-instance.", ".tmp", dir)
            restrictStateFilePermissions(tmp)
            tmp.writeText("port=$port\ntoken=$token\n", Charsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(),
                    windowsStateFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(tmp.toPath(), windowsStateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            restrictStateFilePermissions(windowsStateFile)
            true
        } catch (_: Exception) {
            try { tmp?.delete() } catch (_: Exception) {}
            false
        }
    }

    private fun readWindowsState(): Pair<Int, String>? {
        return try {
            if (!windowsStateFile.isFile) return null
            if (windowsStateFile.length() > MAX_STATE_BYTES) return null
            val values = windowsStateFile.readText(Charsets.UTF_8).lines()
                .mapNotNull { line ->
                    val eq = line.indexOf('=')
                    if (eq <= 0) null else line.substring(0, eq).trim() to line.substring(eq + 1).trim()
                }.toMap()
            val port = values["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val token = values["token"]?.takeIf { it.isNotBlank() && it.length <= 128 } ?: return null
            port to token
        } catch (_: Exception) {
            null
        }
    }

    private fun forwardWindowsOnce(payload: String?): Boolean {
        val (port, token) = readWindowsState() ?: return false
        return try {
            val raw = payload?.trim()?.takeIf { it.isNotEmpty() } ?: SHOW_COMMAND
            val message = if (isAllowedMessage(raw)) raw else SHOW_COMMAND
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), connectTimeoutMs)
                val bytes = "$token\n$message\n".toByteArray(Charsets.UTF_8)
                socket.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Runs [block] while holding the Windows primary lock and releases the probe lock file afterwards.
     * Returns null if another primary holds the lock.
     */
    fun <T> withPrimaryLock(block: () -> T): T? {
        if (os != DesktopOs.Windows) return block()
        if (!tryAcquireWindowsLock()) return null
        return try {
            block()
        } finally {
            releaseWindowsLock()
            try { Files.deleteIfExists(windowsLockFile.toPath()) } catch (_: Exception) {}
            try {
                if (paths.runtimeDir.listFiles()?.isEmpty() == true) paths.runtimeDir.delete()
            } catch (_: Exception) {}
        }
    }

    /** Non-destructive probe used by cleanup mode to refuse touching data while a primary is running. */
    fun isAnotherInstanceRunning(): Boolean {
        if (os != DesktopOs.Windows) return false
        val lockFile = windowsLockFile
        if (!lockFile.isFile) return false
        var raf: RandomAccessFile? = null
        var channel: java.nio.channels.FileChannel? = null
        var lock: FileLock? = null
        return try {
            raf = RandomAccessFile(lockFile, "rw")
            channel = raf.channel
            lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            }
            if (lock == null) {
                true
            } else {
                try { lock.release() } catch (_: Exception) {}
                false
            }
        } catch (_: Exception) {
            true
        } finally {
            try { if (channel != null) channel.close() } catch (_: Exception) {}
            try { if (raf != null) raf.close() } catch (_: Exception) {}
        }
    }

    /** Deletes state/socket files and releases the Windows lock on primary shutdown. */
    fun cleanup() {
        if (os == DesktopOs.Windows) {
            try { Files.deleteIfExists(windowsStateFile.toPath()) } catch (_: Exception) {}
            releaseWindowsLock()
        } else {
            try { socketPath.delete() } catch (_: Exception) {}
        }
    }
}

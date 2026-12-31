package com.vabotham.shared.platform

import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.thread

/**
 * Single-instance IPC via JDK Unix domain sockets.
 * Second launches forward vabotham:// deep links to the primary instance and exit.
 */
class SingleInstance(
    private val env: Map<String, String> = System.getenv(),
) {
    companion object {
        const val SHOW_COMMAND = "__show__"
        private const val MAX_MESSAGE_BYTES = 4096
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
            }
        }

        internal fun isAllowedMessage(msg: String): Boolean {
            if (msg == SHOW_COMMAND) return true
            if (!msg.startsWith("vabotham://")) return false
            if (msg.any { it.code < 0x20 || it.code == 0x7F }) return false
            return msg.toByteArray(Charsets.UTF_8).size <= MAX_MESSAGE_BYTES
        }
    }

    val socketPath: File by lazy {
        val runtimeDir = env["XDG_RUNTIME_DIR"]?.takeIf { it.isNotBlank() }
            ?: (env["HOME"]?.let { "$it/.cache" } ?: System.getProperty("java.io.tmpdir"))
        val dir = File(runtimeDir, "vabotham")
        try {
            Files.createDirectories(dir.toPath(), PosixFilePermissions.asFileAttribute(OWNER_DIR_PERMS))
        } catch (_: UnsupportedOperationException) {
            dir.mkdirs()
        }
        setPosixPerms(dir, OWNER_DIR_PERMS)
        File(dir, "single-instance.sock")
    }

    fun tryForward(payload: String?): Boolean {
        if (!socketPath.exists()) return false
        return try {
            SocketChannel.open(UnixDomainSocketAddress.of(socketPath.toPath())).use { channel ->
                val raw = payload?.trim()?.takeIf { it.isNotEmpty() } ?: SHOW_COMMAND
                // Fall back to SHOW_COMMAND if payload is disallowed or oversized so we still
                // signal the running primary instance instead of returning false and stealing its socket.
                val message = if (isAllowedMessage(raw)) raw else SHOW_COMMAND
                val bytes = message.toByteArray(Charsets.UTF_8) + '\n'.code.toByte()
                val buf = java.nio.ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) channel.write(buf)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun listen(onMessage: (String) -> Unit): ServerSocketChannel? {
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
                            val out = java.io.ByteArrayOutputStream()
                            val buf = java.nio.ByteBuffer.allocate(1024)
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
            server
        } catch (_: Exception) {
            null
        }
    }
}

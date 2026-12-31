package com.vabotham.shared.platform

import java.util.concurrent.TimeUnit

/** Result of reading a secret without conflating missing values with unavailable storage. */
sealed interface SecretReadResult {
    data class Found(val value: String) : SecretReadResult
    data object Missing : SecretReadResult
    data object Unavailable : SecretReadResult
}

/** OS keyring-backed token storage (Linux Secret Service via secret-tool, Windows Credential Manager). */
interface SecretStore {
    fun isAvailable(): Boolean = true
    fun store(key: String, value: String): Boolean
    fun read(key: String): SecretReadResult
    fun clear(key: String): Boolean
}

fun defaultSecretStore(os: DesktopOs = DesktopOs.detect()): SecretStore = when (os) {
    DesktopOs.Windows -> WindowsCredentialStore
    DesktopOs.Linux -> SecretToolStore
}

object SecretToolStore : SecretStore {
    private const val SCHEMA = "com.vabotham.auth"

    private sealed interface RunResult {
        data class Completed(val exitCode: Int, val output: String) : RunResult
        data object Failed : RunResult
    }

    private fun run(args: List<String>, stdin: String? = null): RunResult {
        return try {
            val process = ProcessBuilder(args).redirectErrorStream(true).start()
            if (stdin != null) {
                process.outputStream.use { it.write(stdin.toByteArray()) }
            } else {
                process.outputStream.close()
            }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
                RunResult.Failed
            } else {
                val output = process.inputStream.bufferedReader().readText()
                RunResult.Completed(process.exitValue(), output)
            }
        } catch (_: Exception) {
            RunResult.Failed
        }
    }

    private fun isNotFoundExit(code: Int): Boolean = code == 0 || code == 1

    override fun isAvailable(): Boolean {
        // secret-tool --version exits 2 on GNOME libsecret; a read-only probe tests both binary and Secret Service D-Bus.
        val result = run(listOf("secret-tool", "search", "xdg:schema", "$SCHEMA.probe"))
        return result is RunResult.Completed && result.exitCode == 0
    }

    override fun store(key: String, value: String): Boolean {
        val result = run(
            listOf(
                "secret-tool", "store", "--label", "VaboTham $key",
                "xdg:schema", SCHEMA, "key", key,
            ),
            stdin = value,
        )
        return result is RunResult.Completed && result.exitCode == 0
    }

    override fun read(key: String): SecretReadResult {
        val first = run(listOf("secret-tool", "lookup", "xdg:schema", SCHEMA, "key", key))
        when (first) {
            RunResult.Failed -> return SecretReadResult.Unavailable
            is RunResult.Completed -> if (first.exitCode == 0 && first.output.isNotEmpty()) {
                return SecretReadResult.Found(first.output)
            }
        }
        val fallback = run(listOf("secret-tool", "lookup", "key", key))
        return when (fallback) {
            RunResult.Failed -> SecretReadResult.Unavailable
            is RunResult.Completed -> when {
                fallback.exitCode == 0 && fallback.output.isNotEmpty() -> SecretReadResult.Found(fallback.output)
                isNotFoundExit(fallback.exitCode) || first.let { isNotFoundExit(it.exitCode) } ->
                    SecretReadResult.Missing
                else -> SecretReadResult.Unavailable
            }
        }
    }

    override fun clear(key: String): Boolean {
        val result = run(listOf("secret-tool", "clear", "xdg:schema", SCHEMA, "key", key))
        run(listOf("secret-tool", "clear", "key", key))
        return result is RunResult.Completed && result.exitCode == 0
    }
}

class InMemorySecretStore : SecretStore {
    private val map = mutableMapOf<String, String>()
    override fun store(key: String, value: String): Boolean { map[key] = value; return true }
    override fun read(key: String): SecretReadResult = map[key]?.let { SecretReadResult.Found(it) } ?: SecretReadResult.Missing
    override fun clear(key: String): Boolean { map.remove(key); return true }
}

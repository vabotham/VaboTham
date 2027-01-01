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

internal sealed interface SecretToolCommandResult {
    data class Completed(val exitCode: Int, val output: String) : SecretToolCommandResult
    data object Failed : SecretToolCommandResult
}

private const val SECRET_TOOL_SCHEMA = "com.vabotham.auth"

private fun isSecretToolNotFound(result: SecretToolCommandResult.Completed): Boolean =
    result.output.isEmpty() && (result.exitCode == 0 || result.exitCode == 1)

internal fun readSecretToolResult(
    key: String,
    runner: (List<String>, String?) -> SecretToolCommandResult,
): SecretReadResult {
    val first = runner(listOf("secret-tool", "lookup", "xdg:schema", SECRET_TOOL_SCHEMA, "key", key), null)
    when (first) {
        SecretToolCommandResult.Failed -> return SecretReadResult.Unavailable
        is SecretToolCommandResult.Completed -> {
            if (first.exitCode == 0 && first.output.isNotEmpty()) {
                return SecretReadResult.Found(first.output)
            }
            if (!isSecretToolNotFound(first)) return SecretReadResult.Unavailable
        }
    }
    val fallback = runner(listOf("secret-tool", "lookup", "key", key), null)
    return when (fallback) {
        SecretToolCommandResult.Failed -> SecretReadResult.Unavailable
        is SecretToolCommandResult.Completed -> when {
            fallback.exitCode == 0 && fallback.output.isNotEmpty() -> SecretReadResult.Found(fallback.output)
            isSecretToolNotFound(fallback) -> SecretReadResult.Missing
            else -> SecretReadResult.Unavailable
        }
    }
}


internal fun clearSecretToolResult(
    key: String,
    runner: (List<String>, String?) -> SecretToolCommandResult,
): Boolean {
    fun success(result: SecretToolCommandResult): Boolean = when (result) {
        SecretToolCommandResult.Failed -> false
        is SecretToolCommandResult.Completed ->
            result.output.isEmpty() && (result.exitCode == 0 || result.exitCode == 1)
    }
    val schema = runner(listOf("secret-tool", "clear", "xdg:schema", SECRET_TOOL_SCHEMA, "key", key), null)
    val legacy = runner(listOf("secret-tool", "clear", "key", key), null)
    return success(schema) && success(legacy)
}

object SecretToolStore : SecretStore {
    private const val SCHEMA = SECRET_TOOL_SCHEMA

    private fun run(args: List<String>, stdin: String? = null): SecretToolCommandResult {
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
                SecretToolCommandResult.Failed
            } else {
                val output = process.inputStream.bufferedReader().readText()
                SecretToolCommandResult.Completed(process.exitValue(), output)
            }
        } catch (_: Exception) {
            SecretToolCommandResult.Failed
        }
    }

    override fun isAvailable(): Boolean {
        // secret-tool --version exits 2 on GNOME libsecret; a read-only probe tests both binary and Secret Service D-Bus.
        val result = run(listOf("secret-tool", "search", "xdg:schema", "$SCHEMA.probe"))
        return result is SecretToolCommandResult.Completed && result.exitCode == 0
    }

    override fun store(key: String, value: String): Boolean {
        val result = run(
            listOf(
                "secret-tool", "store", "--label", "VaboTham $key",
                "xdg:schema", SCHEMA, "key", key,
            ),
            stdin = value,
        )
        return result is SecretToolCommandResult.Completed && result.exitCode == 0
    }

    override fun read(key: String): SecretReadResult =
        readSecretToolResult(key) { args, stdin -> run(args, stdin) }

    override fun clear(key: String): Boolean =
        clearSecretToolResult(key) { args, stdin -> run(args, stdin) }
}

class InMemorySecretStore : SecretStore {
    private val map = mutableMapOf<String, String>()
    override fun store(key: String, value: String): Boolean { map[key] = value; return true }
    override fun read(key: String): SecretReadResult = map[key]?.let { SecretReadResult.Found(it) } ?: SecretReadResult.Missing
    override fun clear(key: String): Boolean { map.remove(key); return true }
}

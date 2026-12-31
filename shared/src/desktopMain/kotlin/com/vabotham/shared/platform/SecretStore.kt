package com.vabotham.shared.platform

import java.util.concurrent.TimeUnit

/** libsecret-backed token storage via secret-tool using the existing com.vabotham.auth schema. */
interface SecretStore {
    fun isAvailable(): Boolean = true
    fun store(key: String, value: String): Boolean
    fun lookup(key: String): String?
    fun clear(key: String): Boolean
}

object SecretToolStore : SecretStore {
    private const val SCHEMA = "com.vabotham.auth"

    private fun run(args: List<String>, stdin: String? = null): Pair<Int, String> {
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
                return 1 to ""
            }
            val output = process.inputStream.bufferedReader().readText()
            process.exitValue() to output
        } catch (_: Exception) {
            1 to ""
        }
    }

    override fun isAvailable(): Boolean {
        // secret-tool --version exits 2 on GNOME libsecret; a read-only probe tests both binary and Secret Service D-Bus.
        val (code, _) = run(listOf("secret-tool", "search", "xdg:schema", "$SCHEMA.probe"))
        return code == 0
    }

    override fun store(key: String, value: String): Boolean {
        val (code, _) = run(
            listOf(
                "secret-tool", "store", "--label", "VaboTham $key",
                "xdg:schema", SCHEMA, "key", key,
            ),
            stdin = value,
        )
        return code == 0
    }

    override fun lookup(key: String): String? {
        val (code, out) = run(listOf("secret-tool", "lookup", "xdg:schema", SCHEMA, "key", key))
        if (code == 0 && out.isNotEmpty()) return out
        val (fallbackCode, fallbackOut) = run(listOf("secret-tool", "lookup", "key", key))
        return if (fallbackCode == 0 && fallbackOut.isNotEmpty()) fallbackOut else null
    }

    override fun clear(key: String): Boolean {
        val (code, _) = run(listOf("secret-tool", "clear", "xdg:schema", SCHEMA, "key", key))
        run(listOf("secret-tool", "clear", "key", key))
        return code == 0
    }
}

class InMemorySecretStore : SecretStore {
    private val map = mutableMapOf<String, String>()
    override fun store(key: String, value: String): Boolean { map[key] = value; return true }
    override fun lookup(key: String): String? = map[key]
    override fun clear(key: String): Boolean { map.remove(key); return true }
}

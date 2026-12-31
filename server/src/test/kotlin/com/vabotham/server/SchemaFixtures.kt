package com.vabotham.server

import java.io.File
import java.sql.Connection

/** Test-only helpers for inspecting the Flyway SQL migrations. */
object SchemaFixtures {
    fun findRepoRoot(): File {
        var current: File? = File(System.getProperty("user.dir")).absoluteFile
        while (current != null) {
            if (File(current, "settings.gradle.kts").isFile &&
                File(current, "server/src/main/resources/db/migration").isDirectory
            ) {
                return current
            }
            current = current.parentFile
        }
        error("Could not locate repository root from ${System.getProperty("user.dir")}")
    }

    fun migrationFiles(): List<Pair<String, File>> {
        val root = findRepoRoot()
        val dir = File(root, "server/src/main/resources/db/migration")
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".sql") }
            ?.sortedWith(compareBy({ migrationVersion(it.name) }, { it.name }))
            ?.map { it.name to it }
            ?: error("Missing migration directory: $dir")
    }

    private fun migrationVersion(name: String): Int =
        Regex("""^V(\d+)__""").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE

    fun parseSqlStatements(sql: String): List<String> {
        val statements = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        var inQuote = false
        while (i < sql.length) {
            val c = sql[i]
            if (inQuote) {
                current.append(c)
                if (c == '\'') {
                    if (i + 1 < sql.length && sql[i + 1] == '\'') {
                        current.append(sql[i + 1])
                        i += 2
                        continue
                    }
                    inQuote = false
                }
                i++
                continue
            }
            if (c == '\'') {
                inQuote = true
                current.append(c)
                i++
                continue
            }
            if (c == '-' && i + 1 < sql.length && sql[i + 1] == '-') {
                while (i < sql.length && sql[i] != '\n') i++
                continue
            }
            if (c == '$') {
                var tagEnd = -1
                var j = i + 1
                while (j < sql.length && j - i <= 32 && (sql[j].isLetterOrDigit() || sql[j] == '_')) j++
                if (j < sql.length && sql[j] == '$') {
                    tagEnd = j
                }
                if (tagEnd >= 0) {
                    val tag = sql.substring(i, tagEnd + 1)
                    val close = sql.indexOf(tag, tagEnd + 1)
                    if (close >= 0) {
                        current.append(sql, i, close + tag.length)
                        i = close + tag.length
                        continue
                    }
                }
            }
            if (c == ';') {
                val statement = current.toString().trim()
                if (statement.isNotEmpty()) statements.add(statement)
                current.clear()
                i++
                continue
            }
            current.append(c)
            i++
        }
        val trailing = current.toString().trim()
        if (trailing.isNotEmpty()) statements.add(trailing)
        return statements
    }

    fun normalizeSql(sql: String): String = sql.trim().replace(Regex("\\s+"), " ")

    /** Applies Flyway SQL statements directly, simulating a pre-Flyway existing schema. */
    fun applyMigrationFiles(connection: Connection, maxVersion: Int? = null) {
        for ((name, file) in migrationFiles()) {
            val version = Regex("""^V(\d+)__""").find(name)?.groupValues?.get(1)?.toIntOrNull()
            if (maxVersion != null && version != null && version > maxVersion) continue
            for (statement in parseSqlStatements(file.readText())) {
                connection.createStatement().use { it.execute(statement) }
            }
        }
    }

    fun allMigrationStatements(root: File): List<String> {
        val dir = File(root, "server/src/main/resources/db/migration")
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".sql") }!!
            .sortedWith(compareBy({ migrationVersion(it.name) }, { it.name }))
            .flatMap { parseSqlStatements(it.readText()) }
            .map { normalizeSql(it) }
    }
}

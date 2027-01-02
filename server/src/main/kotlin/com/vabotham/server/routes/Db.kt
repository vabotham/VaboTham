package com.vabotham.server.routes

import com.vabotham.server.http.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.SQLException
import java.util.UUID
import javax.sql.DataSource

private val CONSTRAINT_BAD_REQUEST_STATES = setOf(
    "23503", "22P02", "23514", "22007", "22008", "23502", "22003", "22001",
)

typealias Row = Map<String, Any?>

/** Small JDBC wrapper supporting PostgreSQL-style $1..$n placeholders and mapped SQL errors. */
class Db(private val dataSource: DataSource) {
    private val log = LoggerFactory.getLogger(Db::class.java)

    suspend fun <T> read(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        try {
            dataSource.connection.use { conn -> block(conn) }
        } catch (e: SQLException) {
            throw mapSqlException(e)
        }
    }

    suspend fun <T> tx(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        dataSource.connection.use { conn ->
            val previousAutoCommit = conn.autoCommit
            conn.autoCommit = false
            try {
                val result = block(conn)
                conn.commit()
                result
            } catch (e: Throwable) {
                try {
                    conn.rollback()
                } catch (_: Throwable) {
                }
                if (e is SQLException) throw mapSqlException(e) else throw e
            } finally {
                try {
                    conn.autoCommit = previousAutoCommit
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Multi-query read with a consistent repeatable-read snapshot. */
    suspend fun <T> readSnapshot(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        dataSource.connection.use { conn ->
            val previousAutoCommit = conn.autoCommit
            conn.autoCommit = false
            try {
                conn.createStatement().use { statement ->
                    statement.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY")
                }
                val result = block(conn)
                conn.rollback()
                result
            } catch (e: Throwable) {
                try {
                    conn.rollback()
                } catch (_: Throwable) {
                }
                if (e is SQLException) throw mapSqlException(e) else throw e
            } finally {
                try {
                    conn.autoCommit = previousAutoCommit
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Transaction for user data writes: serializes with account deletion and rejects deleted accounts. */
    suspend fun <T> txForUser(userId: String, block: (Connection) -> T): T = tx { conn ->
        conn.lockActiveAccountLifecycle(userId)
        block(conn)
    }

    private fun mapSqlException(e: SQLException): ApiException {
        val state = findSqlState(e)
        return when (state) {
            "23505" -> ApiException.conflict("a record with the same unique value already exists")
            "40001", "40P01" -> ApiException.conflict("concurrent modification conflict, please retry")
            in CONSTRAINT_BAD_REQUEST_STATES -> ApiException.badRequest(
                "invalid input, reference, or constraint violation",
            )
            else -> {
                log.error("DB error", e)
                ApiException.internalError()
            }
        }
    }

    private fun findSqlState(error: Throwable): String? {
        var current: Throwable? = error
        val seen = HashSet<Throwable>()
        while (current != null && seen.add(current)) {
            if (current is SQLException && !current.sqlState.isNullOrEmpty()) return current.sqlState
            current = current.cause
        }
        return null
    }

}

private fun prepareStatement(conn: Connection, sql: String, params: Array<out Any?>): PreparedStatement {
    val indexes = ArrayList<Int>()
    val rewritten = StringBuilder(sql.length)
    var i = 0
    while (i < sql.length) {
        val ch = sql[i]
        // Copy single-quoted SQL literals verbatim (including doubled '' escapes).
        if (ch == '\'') {
            rewritten.append(ch)
            i++
            while (i < sql.length) {
                val literalCh = sql[i]
                rewritten.append(literalCh)
                i++
                if (literalCh == '\'') {
                    if (i < sql.length && sql[i] == '\'') {
                        rewritten.append('\'')
                        i++
                    } else {
                        break
                    }
                }
            }
            continue
        }
        // Copy line comments verbatim.
        if (ch == '-' && i + 1 < sql.length && sql[i + 1] == '-') {
            while (i < sql.length) {
                val commentCh = sql[i]
                rewritten.append(commentCh)
                i++
                if (commentCh == '\n') break
            }
            continue
        }
        if (ch == '$' && i + 1 < sql.length && sql[i + 1].isDigit()) {
            var end = i + 1
            while (end < sql.length && sql[end].isDigit()) end++
            val index = sql.substring(i + 1, end).toInt()
            require(index in 1..params.size) { "Missing SQL parameter \$$index" }
            indexes.add(index)
            rewritten.append('?')
            i = end
            continue
        }
        rewritten.append(ch)
        i++
    }
    val statement = conn.prepareStatement(rewritten.toString())
    indexes.forEachIndexed { position, index ->
        statement.setObject(position + 1, params[index - 1])
    }
    return statement
}

fun Connection.query(sql: String, vararg params: Any?): List<Row> {
    prepareStatement(this, sql, params).use { statement ->
        statement.executeQuery().use { rs ->
            val meta = rs.metaData
            val columns = (1..meta.columnCount).map { meta.getColumnLabel(it) }
            val rows = ArrayList<Row>()
            while (rs.next()) {
                val row = LinkedHashMap<String, Any?>(columns.size)
                for (i in columns.indices) row[columns[i]] = rs.getObject(i + 1)
                rows.add(row)
            }
            return rows
        }
    }
}

fun Connection.execute(sql: String, vararg params: Any?): Int {
    prepareStatement(this, sql, params).use { statement ->
        return statement.executeUpdate()
    }
}

fun Connection.uuidArray(ids: Collection<String>): java.sql.Array =
    createArrayOf("uuid", ids.map(UUID::fromString).toTypedArray())

fun Connection.textArray(values: Collection<String>): java.sql.Array =
    createArrayOf("text", values.toTypedArray())

fun Connection.booleanArray(values: Collection<Boolean>): java.sql.Array =
    createArrayOf("boolean", values.toTypedArray())

fun Row.str(column: String): String = this[column] as String
fun Row.strOrNull(column: String): String? = this[column] as String?
fun Row.intOrNull(column: String): Int? = (this[column] as? Number)?.toInt()
fun Row.long(column: String): Long = (this[column] as Number).toLong()
fun Row.bool(column: String): Boolean = this[column] as Boolean

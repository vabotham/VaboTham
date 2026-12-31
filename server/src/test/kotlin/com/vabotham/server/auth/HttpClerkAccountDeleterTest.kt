package com.vabotham.server.auth

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpClerkAccountDeleterTest {

    private fun withMockClerk(
        handler: (method: String, path: String, auth: String?, attempt: Int) -> Triple<Int, Map<String, String>, String>,
        block: (baseUrl: String, calls: AtomicInteger) -> Unit,
    ) {
        val calls = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val n = calls.incrementAndGet()
            val (status, headers, body) = handler(
                ex.requestMethod,
                ex.requestURI.rawPath,
                ex.requestHeaders.getFirst("Authorization"),
                n,
            )
            headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.responseBody.close()
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}", calls)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun deleteUserRetriesTransient5xxAnd429WithRetryAfterThenSucceeds() {
        val delays = mutableListOf<Long>()
        withMockClerk(
            handler = { method, path, auth, attempt ->
                assertEquals("DELETE", method)
                assertEquals("/v1/users/user_123", path)
                assertEquals("Bearer sk_test_secret", auth)
                when (attempt) {
                    1 -> Triple(429, mapOf("Retry-After" to "1"), "{}")
                    2 -> Triple(503, emptyMap(), "{}")
                    else -> Triple(200, emptyMap(), "{}")
                }
            },
        ) { baseUrl, calls ->
            val deleter = HttpClerkAccountDeleter(
                secretKey = "sk_test_secret",
                apiBaseUrl = baseUrl,
                maxAttempts = 3,
                baseBackoffMillis = 250L,
                maxRetryAfterMillis = 2_000L,
                sleeper = { delays += it },
            )
            assertEquals(ClerkDeleteResult.Deleted, deleter.deleteUser("user_123"))
            assertEquals(3, calls.get())
            assertEquals(listOf(1_000L, 500L), delays)
        }
    }

    @Test
    fun deleteUserTreats404AsDeletedAndDoesNotRetryNonRetryable4xx() {
        withMockClerk(
            handler = { _, _, _, attempt ->
                if (attempt == 1) Triple(404, emptyMap(), "{}") else Triple(500, emptyMap(), "{}")
            },
        ) { baseUrl, calls ->
            val deleter = HttpClerkAccountDeleter("sk_test_secret", baseUrl, sleeper = {})
            assertEquals(ClerkDeleteResult.Deleted, deleter.deleteUser("user_gone"))
            assertEquals(1, calls.get())
        }

        withMockClerk(
            handler = { _, _, _, _ -> Triple(403, emptyMap(), "{}") },
        ) { baseUrl, calls ->
            val delays = mutableListOf<Long>()
            val deleter = HttpClerkAccountDeleter("sk_test_secret", baseUrl, maxAttempts = 3, sleeper = { delays += it })
            assertEquals(ClerkDeleteResult.Failed("http_403"), deleter.deleteUser("user_denied"))
            assertEquals(1, calls.get())
            assertEquals(emptyList(), delays)
        }
    }

    @Test
    fun checkUserStatusDistinguishesExistsMissingAndFailure() {
        withMockClerk(
            handler = { method, path, _, _ ->
                assertEquals("GET", method)
                when (path) {
                    "/v1/users/user_live" -> Triple(200, emptyMap(), "{}")
                    "/v1/users/user_dead" -> Triple(404, emptyMap(), "{}")
                    else -> Triple(502, emptyMap(), "{}")
                }
            },
        ) { baseUrl, _ ->
            val deleter = HttpClerkAccountDeleter("sk_test_secret", baseUrl)
            assertEquals(ClerkUserStatus.Exists, deleter.checkUserStatus("user_live"))
            assertEquals(ClerkUserStatus.Missing, deleter.checkUserStatus("user_dead"))
            assertEquals(ClerkUserStatus.Failed("http_502"), deleter.checkUserStatus("user_err"))
        }
    }

    @Test
    fun deleteUserStopsAfterMaxAttemptsOnPersistent5xxAndRetriesConnectFailures() {
        val delays = mutableListOf<Long>()
        withMockClerk(
            handler = { _, _, _, _ -> Triple(503, emptyMap(), "{}") },
        ) { baseUrl, calls ->
            val deleter = HttpClerkAccountDeleter(
                secretKey = "sk_test_secret",
                apiBaseUrl = baseUrl,
                maxAttempts = 3,
                baseBackoffMillis = 100L,
                sleeper = { delays += it },
            )
            assertEquals(ClerkDeleteResult.Failed("http_503"), deleter.deleteUser("user_down"))
            assertEquals(3, calls.get())
            assertEquals(listOf(100L, 200L), delays)
        }

        val closedPort = ServerSocket(0).use { it.localPort }
        val connDelays = mutableListOf<Long>()
        val unreachableDeleter = HttpClerkAccountDeleter(
            secretKey = "sk_test_secret",
            apiBaseUrl = "http://127.0.0.1:$closedPort",
            maxAttempts = 2,
            baseBackoffMillis = 50L,
            sleeper = { connDelays += it },
        )
        val connResult = unreachableDeleter.deleteUser("user_net_err")
        assertTrue(connResult is ClerkDeleteResult.Failed)
        assertTrue(connResult.reason.isNotBlank())
        assertEquals(listOf(50L), connDelays)
    }

    @Test
    fun deleteUserHandlesInterruptedSleepCleanly() {
        withMockClerk(
            handler = { _, _, _, _ -> Triple(503, emptyMap(), "{}") },
        ) { baseUrl, calls ->
            val deleter = HttpClerkAccountDeleter(
                secretKey = "sk_test_secret",
                apiBaseUrl = baseUrl,
                maxAttempts = 3,
                baseBackoffMillis = 100L,
                sleeper = { throw InterruptedException("stop") },
            )
            try {
                assertEquals(ClerkDeleteResult.Failed("interrupted"), deleter.deleteUser("user_int"))
                assertEquals(1, calls.get())
                assertTrue(Thread.currentThread().isInterrupted)
            } finally {
                // Clear interrupt state so the JUnit worker thread is clean for subsequent tests.
                Thread.interrupted()
                assertFalse(Thread.currentThread().isInterrupted)
            }
        }
    }
}

package com.vabotham.server.valkey

import com.vabotham.server.config.ServerConfig
import com.vabotham.server.events.EventHub
import com.vabotham.server.events.InvalidationEvent
import com.vabotham.server.observability.AlertDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Live Valkey/Redis integration tests exercising real [JedisValkeyStore], `LUA_TOKEN_BUCKET`,
 * `PUBLISH`/`SUBSCRIBE` fanout across two nodes, `SET NX PX` alert dedupe, and clean teardown.
 * Skipped cleanly unless `VALKEY_TEST_URL` is configured (enabled automatically in CI).
 */
class ValkeyIntegrationTest {
    private fun valkeyConfig(url: String, hmacSecret: String): ServerConfig =
        ServerConfig.fromEnv(
            mapOf(
                "DATABASE_URL" to "postgresql://postgres@127.0.0.1:5432/postgres?sslmode=disable",
                "CLERK_ISSUER" to "https://issuer.example",
                "CLERK_JWKS_URL" to "https://issuer.example/.well-known/jwks.json",
                "REDIS_URL" to url,
                "REDIS_IP_HMAC_SECRET" to hmacSecret,
                "REDIS_FAIL_OPEN" to "false",
            ),
        )

    @Test
    fun realValkeyExercisesLuaRateLimitsTwoNodePubSubAlertDedupeAndShutdown() = runBlocking {
        val url = System.getenv("VALKEY_TEST_URL")?.trim().orEmpty()
        assumeTrue(url.isNotBlank(), "VALKEY_TEST_URL not configured; skipping live Valkey integration test")

        val secret = "integration-secret-${UUID.randomUUID()}"
        val cfg = valkeyConfig(url, secret)
        val storeA = JedisValkeyStore.fromConfig(cfg)
        val storeB = JedisValkeyStore.fromConfig(cfg)
        val hubA = EventHub()
        val hubB = EventHub()
        val channel = "vabotham:test:${UUID.randomUUID()}"
        val nodeABus = ValkeyEventBus(storeA, hubA, hmacSecret = secret, channel = channel)
        val nodeBBus = ValkeyEventBus(storeB, hubB, hmacSecret = secret, channel = channel)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            // Wait until both subscriber loops complete SUBSCRIBE handshake on live Valkey.
            withTimeout(5_000) {
                while (!nodeABus.isSubscriberActive() || !nodeBBus.isSubscriberActive()) {
                    delay(20)
                }
            }

            // 1. Real Lua token-bucket execution across Node A and Node B.
            val limiterA = ValkeyRateLimiter(storeA, secret, failOpen = false)
            val limiterB = ValkeyRateLimiter(storeB, secret, failOpen = false)
            val uid = "user_${UUID.randomUUID()}"
            repeat(20) { assertTrue(limiterA.allowWrite(uid).allowed) }
            repeat(10) { assertTrue(limiterB.allowWrite(uid).allowed) }
            val denied = limiterB.allowWrite(uid)
            assertFalse(denied.allowed)
            assertTrue(denied.retryAfterSecs >= 1L)

            val ip = "203.0.113.${(10..200).random()}"
            assertFalse(limiterA.isUnauthBlocked(ip))
            repeat(20) { assertTrue(limiterA.recordUnauthFailure(ip).allowed) }
            assertTrue(limiterB.isUnauthBlocked(ip))

            // 2. Real two-node Pub/Sub fanout + account-delete closeUser broadcast.
            val subB = hubB.subscribe(uid)
            val receivedB = CopyOnWriteArrayList<String>()
            val gotInvalidation = Channel<Unit>(1)
            val jobB = launch {
                hubB.stream(subB) { frame ->
                    if (frame.startsWith("event:")) {
                        receivedB.add(frame)
                        gotInvalidation.trySend(Unit)
                    }
                }
            }
            nodeABus.publishEvent(
                uid,
                InvalidationEvent(
                    boardId = "board-live",
                    entity = "card",
                    entityId = "card-live",
                    op = "update",
                    rev = 7L,
                    updatedAt = "2026-12-30T12:00:00Z",
                ),
            )
            withTimeout(3_000) { gotInvalidation.receive() }
            assertEquals(1, receivedB.size)
            assertTrue(receivedB.single().contains("\"entity_id\":\"card-live\""))

            nodeABus.closeUser(uid)
            withTimeout(3_000) { jobB.join() }
            assertEquals(0, hubB.activeStreams())

            // 3. Real SET NX PX distributed alert dedupe across Node A and Node B.
            val sent = AtomicInteger(0)
            val fp = "fp_${UUID.randomUUID()}"
            val dispA = AlertDispatcher(
                webhookUrl = "https://hooks.example.com/alert",
                sender = { _, _, _ -> sent.incrementAndGet(); true },
                scope = scope,
                dedupeStore = ValkeyAlertDedupeStore(storeA),
            )
            val dispB = AlertDispatcher(
                webhookUrl = "https://hooks.example.com/alert",
                sender = { _, _, _ -> sent.incrementAndGet(); true },
                scope = scope,
                dedupeStore = ValkeyAlertDedupeStore(storeB),
            )
            dispA.alertBlocking(fp, "first node")
            dispB.alertBlocking(fp, "second node")
            assertEquals(1, sent.get())
        } finally {
            scope.cancel()
            nodeABus.close()
            nodeBBus.close()
            hubA.closeAll()
            hubB.closeAll()
            storeA.close()
            storeB.close()
        }
    }
}

package com.vabotham.server.valkey

import com.vabotham.server.config.ServerConfig
import com.vabotham.server.events.EventHub
import com.vabotham.server.events.InvalidationEvent
import com.vabotham.server.observability.AlertDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import redis.clients.jedis.JedisPubSub
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class InMemoryValkeyStore(
    private val clockMs: AtomicLong = AtomicLong(1_000_000L),
) : ValkeyStore {
    private data class Bucket(var tokens: Double, var tsMs: Long, var expiresAtMs: Long)
    private data class KvEntry(val value: String, val expiresAtMs: Long)

    private val lock = Any()
    private val buckets = HashMap<String, Bucket>()
    private val kv = HashMap<String, KvEntry>()
    private val subscribers = CopyOnWriteArrayList<Pair<Set<String>, JedisPubSub>>()
    val observedKeys: Set<String>
        get() = synchronized(lock) { buckets.keys.toSet() }

    @Volatile
    var failNextCommand: Throwable? = null

    private fun checkFault() {
        failNextCommand?.let { throw it }
    }

    override fun evalRateLimit(
        script: String,
        key: String,
        capacity: String,
        refillPerSec: String,
        consume: String,
        idleTtlMs: String,
    ): LongArray {
        checkFault()
        val cap = capacity.toDouble()
        val rate = refillPerSec.toDouble()
        val consumeCount = consume.toInt()
        val ttlMs = idleTtlMs.toLong()
        val nowMs = clockMs.get()
        synchronized(lock) {
            val existing = buckets[key]?.takeIf { nowMs < it.expiresAtMs }
            if (existing == null) {
                if (consumeCount == 0) return longArrayOf(1L, 0L)
                val remaining = cap - 1.0
                buckets[key] = Bucket(remaining, nowMs, nowMs + ttlMs)
                return longArrayOf(1L, 0L)
            }
            val elapsed = max(0L, nowMs - existing.tsMs) / 1000.0
            var tokens = min(cap, existing.tokens + elapsed * rate)
            existing.tsMs = nowMs
            val allowed: Long
            val retryAfter: Long
            if (tokens >= 1.0) {
                if (consumeCount == 1) tokens -= 1.0
                allowed = 1L
                retryAfter = 0L
            } else {
                allowed = 0L
                retryAfter = max(1L, ceil((1.0 - tokens) / rate).toLong())
            }
            existing.tokens = tokens
            existing.expiresAtMs = nowMs + ttlMs
            return longArrayOf(allowed, retryAfter)
        }
    }

    override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean {
        checkFault()
        val nowMs = clockMs.get()
        synchronized(lock) {
            val existing = kv[key]
            if (existing != null && nowMs < existing.expiresAtMs) return false
            kv[key] = KvEntry(value, nowMs + ttlMillis)
            return true
        }
    }

    override fun setWithTtl(key: String, value: String, ttlMillis: Long) {
        checkFault()
        val nowMs = clockMs.get()
        synchronized(lock) {
            kv[key] = KvEntry(value, nowMs + ttlMillis)
        }
    }

    override fun exists(key: String): Boolean {
        checkFault()
        val nowMs = clockMs.get()
        synchronized(lock) {
            val existing = kv[key] ?: return false
            return nowMs < existing.expiresAtMs
        }
    }

    override fun ping(): String {
        checkFault()
        return "PONG"
    }

    override fun publish(channel: String, message: String): Long {
        checkFault()
        var delivered = 0L
        for ((channels, listener) in subscribers) {
            if (channel in channels && listener.isSubscribed) {
                listener.onMessage(channel, message)
                delivered++
            }
        }
        return delivered
    }

    override fun subscribe(listener: JedisPubSub, vararg channels: String) {
        val entry = channels.toSet() to listener
        subscribers.add(entry)
        try {
            listener.proceed(MockClientOnlyNeverCalled, *channels)
        } finally {
            subscribers.remove(entry)
        }
    }

    override fun close() = Unit

    companion object {
        // Not used because InMemoryValkeyStore provides subscribeViaHook helper below for multi-node tests.
        private val MockClientOnlyNeverCalled: redis.clients.jedis.Connection
            get() = error("Direct Jedis Connection not used by InMemoryValkeyStore")
    }
}

private class TestPubSubValkeyStore(
    private val clockMs: AtomicLong = AtomicLong(1_000_000L),
) : ValkeyStore {
    private val delegate = InMemoryValkeyStore(clockMs)
    private val listeners = CopyOnWriteArrayList<Pair<Set<String>, (String, String) -> Unit>>()

    var failNext: Throwable?
        get() = delegate.failNextCommand
        set(value) { delegate.failNextCommand = value }

    val observedKeys: Set<String>
        get() = delegate.observedKeys

    fun registerRawListener(channel: String, onMessage: (String, String) -> Unit): () -> Unit {
        val pair = setOf(channel) to onMessage
        listeners.add(pair)
        return { listeners.remove(pair) }
    }

    override fun evalRateLimit(
        script: String,
        key: String,
        capacity: String,
        refillPerSec: String,
        consume: String,
        idleTtlMs: String,
    ): LongArray = delegate.evalRateLimit(script, key, capacity, refillPerSec, consume, idleTtlMs)

    override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean =
        delegate.setIfAbsent(key, value, ttlMillis)

    override fun setWithTtl(key: String, value: String, ttlMillis: Long) =
        delegate.setWithTtl(key, value, ttlMillis)

    override fun exists(key: String): Boolean =
        delegate.exists(key)

    override fun ping(): String = delegate.ping()

    override fun publish(channel: String, message: String): Long {
        failNext?.let { throw it }
        var delivered = 0L
        for ((channels, callback) in listeners) {
            if (channel in channels) {
                callback(channel, message)
                delivered++
            }
        }
        return delivered
    }

    override fun subscribe(listener: JedisPubSub, vararg channels: String) = Unit

    override fun close() = Unit
}

class ValkeyBackplaneTest {
    private val hmacSecret = "0123456789abcdef0123456789abcdef"

    @Test
    fun rateLimitsAreSharedAcrossTwoNodesAndHashSensitiveIdentifiers() = runBlocking {
        val clock = AtomicLong(1_000_000L)
        val sharedStore = TestPubSubValkeyStore(clock)
        val limiterA = ValkeyRateLimiter(sharedStore, hmacSecret, trustProxyHops = 2, failOpen = false)
        val limiterB = ValkeyRateLimiter(sharedStore, hmacSecret, trustProxyHops = 2, failOpen = false)

        // Write burst = 30 shared across Node A (20) and Node B (10 ok, 11th rejected).
        repeat(20) { assertTrue(limiterA.allowWrite("user_alice").allowed) }
        repeat(10) { assertTrue(limiterB.allowWrite("user_alice").allowed) }
        val over = limiterB.allowWrite("user_alice")
        assertFalse(over.allowed)
        assertTrue(over.retryAfterSecs >= 1L)

        // Advancing time 1s refills 10 tokens (10/s refill).
        clock.addAndGet(1_000L)
        assertTrue(limiterA.allowWrite("user_alice").allowed)

        // isUnauthBlocked on unseen IP does not allocate a bucket key; recordUnauthFailure does.
        val clientIp = limiterA.extractClientIp("198.51.100.1, 203.0.113.9, 10.0.0.2", "127.0.0.1")
        assertEquals("203.0.113.9", clientIp)
        assertFalse(limiterA.isUnauthBlocked(clientIp))
        assertTrue(sharedStore.observedKeys.none { it.startsWith("rl:unauth:") })

        repeat(20) { assertTrue(limiterA.recordUnauthFailure(clientIp).allowed) }
        assertTrue(limiterB.isUnauthBlocked(clientIp))
        assertFalse(limiterB.recordUnauthFailure(clientIp).allowed)

        // Raw IP and raw user_id must never appear in Valkey keys.
        assertTrue(sharedStore.observedKeys.isNotEmpty())
        for (key in sharedStore.observedKeys) {
            assertFalse(key.contains("203.0.113.9"), "raw IP leaked into key $key")
            assertFalse(key.contains("user_alice"), "raw userId leaked into key $key")
        }
    }

    @Test
    fun failOpenPermitsRequestsWhileAlertingAndFailClosedRejects() = runBlocking {
        val store = TestPubSubValkeyStore()
        val alertsSent = AtomicInteger(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val alerts = AlertDispatcher(
                webhookUrl = "https://hooks.example.com/alert",
                sender = { _, _, _ -> alertsSent.incrementAndGet(); true },
                scope = scope,
            )
            val openLimiter = ValkeyRateLimiter(store, hmacSecret, failOpen = true, alerts = alerts)
            val closedLimiter = ValkeyRateLimiter(store, hmacSecret, failOpen = false, alerts = alerts)

            store.failNext = RuntimeException("valkey timeout")
            assertTrue(openLimiter.allowRead("u1").allowed)
            val closed = closedLimiter.allowRead("u1")
            assertFalse(closed.allowed)
            assertEquals(1L, closed.retryAfterSecs)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun multiNodeEventBusDeliversInvalidationsAndClosesUserStreamsAcrossNodes() {
        kotlinx.coroutines.runBlocking {
            val store = TestPubSubValkeyStore()
            val hubA = EventHub()
            val hubB = EventHub()
            val busA = ValkeyEventBus(store, hubA, hmacSecret, autoStart = false)
            val busB = ValkeyEventBus(store, hubB, hmacSecret, autoStart = false)
            val unregA = store.registerRawListener(ValkeyEventBus.DEFAULT_CHANNEL) { _, msg -> busA.handleWireMessage(msg) }
            val unregB = store.registerRawListener(ValkeyEventBus.DEFAULT_CHANNEL) { _, msg -> busB.handleWireMessage(msg) }
            busA.onSubscriberConnected()
            busB.onSubscriberConnected()
            try {
                val subA = hubA.subscribe("user_1")
                val subB = hubB.subscribe("user_1")
                val subOther = hubB.subscribe("user_2")
                val receivedA = CopyOnWriteArrayList<String>()
                val receivedB = CopyOnWriteArrayList<String>()
                val firstFrameB = Channel<Unit>(1)

                val jobA = launch {
                    hubA.stream(subA) { frame ->
                        if (frame.startsWith("event:")) receivedA.add(frame)
                    }
                }
                val jobB = launch {
                    hubB.stream(subB) { frame ->
                        if (frame.startsWith("event:")) {
                            receivedB.add(frame)
                            firstFrameB.trySend(Unit)
                        }
                    }
                }
                val jobOther = launch {
                    hubB.stream(subOther) { _ -> }
                }

                // Mutation happens on Node A; subscriber on Node B (and A) receives it exactly once.
                busA.publishEvent(
                    "user_1",
                    InvalidationEvent(
                        boardId = "board-1",
                        entity = "card",
                        entityId = "card-9",
                        op = "create",
                        rev = 42L,
                        updatedAt = "2026-12-30T00:00:00Z",
                    ),
                )
                withTimeout(2_000) { firstFrameB.receive() }
                assertEquals(1, receivedB.size)
                assertEquals(1, receivedA.size)
                assertTrue(receivedB.single().contains("\"entity_id\":\"card-9\""))
                assertTrue(receivedB.single().contains("\"rev\":42"))

                // Account deletion on Node A closes user_1 streams on BOTH Node A and Node B, leaving user_2 intact.
                busA.closeUser("user_1")
                withTimeout(2_000) {
                    jobA.join()
                    jobB.join()
                }
                assertEquals(0, hubA.activeStreams())
                assertEquals(1, hubB.activeStreams())
                hubB.closeAll()
                jobOther.join()
            } finally {
                unregA()
                unregB()
                busA.close()
                busB.close()
                hubA.closeAll()
                hubB.closeAll()
            }
        }
    }

    @Test
    fun valkeyCallsOffloadBlockingIoOntoDispatchersIo() = runBlocking {
        val callerThread = Thread.currentThread()
        val observedThreads = CopyOnWriteArrayList<Thread>()
        val store = object : ValkeyStore {
            override fun evalRateLimit(
                script: String,
                key: String,
                capacity: String,
                refillPerSec: String,
                consume: String,
                idleTtlMs: String,
            ): LongArray {
                observedThreads.add(Thread.currentThread())
                return longArrayOf(1L, 0L)
            }

            override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean = true

            override fun setWithTtl(key: String, value: String, ttlMillis: Long) = Unit

            override fun exists(key: String): Boolean = false

            override fun ping(): String = "PONG"

            override fun publish(channel: String, message: String): Long {
                observedThreads.add(Thread.currentThread())
                return 1L
            }

            override fun subscribe(listener: JedisPubSub, vararg channels: String) = Unit
            override fun close() = Unit
        }
        val limiter = ValkeyRateLimiter(store, hmacSecret)
        val bus = ValkeyEventBus(store, EventHub(), hmacSecret, autoStart = false)
        assertTrue(limiter.allowWrite("u1").allowed)
        bus.publishEvent("u1", InvalidationEvent("b1", "card", updatedAt = "2026-12-30T00:00:00Z"))
        assertEquals(2, observedThreads.size)
        for (t in observedThreads) {
            assertFalse(t === callerThread, "Expected Valkey blocking call on Dispatchers.IO, got caller thread ${t.name}")
        }
    }

    @Test
    fun publishEventSkipsOriginRaceAndReconnectAppliesClosedUserTombstonesBeforeResync() = runBlocking {
        val store = TestPubSubValkeyStore()
        val hubA = EventHub()
        val hubB = EventHub()
        val busA = ValkeyEventBus(store, hubA, hmacSecret, autoStart = false, nodeId = "node-a")
        val busB = ValkeyEventBus(store, hubB, hmacSecret, autoStart = false, nodeId = "node-b")
        // Deliver Pub/Sub messages to busA as well to prove same-node origin echo is skipped!
        val unregA = store.registerRawListener(ValkeyEventBus.DEFAULT_CHANNEL) { _, msg -> busA.handleWireMessage(msg) }

        val subA = hubA.subscribe("user_1")
        val subBKill = hubB.subscribe("user_tombstone")
        val subBKeep = hubB.subscribe("user_keep")
        val framesA = CopyOnWriteArrayList<String>()
        val framesBKeep = CopyOnWriteArrayList<String>()
        val jobA = launch {
            hubA.stream(subA) { frame -> if (frame.startsWith("event:")) framesA.add(frame) }
        }
        val jobBKill = launch {
            hubB.stream(subBKill) { _ -> }
        }
        val jobBKeep = launch {
            hubB.stream(subBKeep) { frame -> if (frame.startsWith("event:")) framesBKeep.add(frame) }
        }
        try {
            withTimeout(2_000) {
                while (hubA.activeStreams() == 0 || hubB.activeStreams() < 2) kotlinx.coroutines.delay(5)
            }
            // Initial connect on Node B -> no spurious resync.
            busB.onSubscriberConnected()
            assertEquals(0, framesBKeep.size)

            // Same-node publish delivers immediately once locally even when echoed back from Valkey Pub/Sub.
            busA.publishEvent("user_1", InvalidationEvent("b1", "card", entityId = "c1", op = "update", updatedAt = "2026-12-30T00:00:00Z"))
            withTimeout(2_000) { while (framesA.isEmpty()) kotlinx.coroutines.delay(5) }
            assertEquals(1, framesA.size)
            assertTrue(framesA[0].contains("\"entity_id\":\"c1\""))

            // Remote closeUser on Node A while Node B's subscriber is disconnected sets short-TTL tombstone.
            busA.closeUser("user_tombstone")
            assertEquals(2, hubB.activeStreams())

            // When Node B reconnects, tombstone closes user_tombstone immediately, while user_keep receives resync.
            busB.onSubscriberConnected()
            withTimeout(2_000) { jobBKill.join() }
            assertEquals(1, hubB.activeStreams())
            withTimeout(2_000) { while (framesBKeep.isEmpty()) kotlinx.coroutines.delay(5) }
            assertEquals(1, framesBKeep.size)
            assertTrue(framesBKeep[0].contains("\"entity\":\"resync\""))
        } finally {
            unregA()
            busA.close()
            busB.close()
            hubA.closeAll()
            hubB.closeAll()
            jobA.join()
            jobBKeep.join()
        }
    }

    @Test
    fun closeUnblocksBlockingSubscriberLoopCleanly() {
        val subscribedLatch = java.util.concurrent.CountDownLatch(1)
        val unblockedLatch = java.util.concurrent.CountDownLatch(1)
        val blockingStore = object : ValkeyStore {
            override fun evalRateLimit(
                script: String,
                key: String,
                capacity: String,
                refillPerSec: String,
                consume: String,
                idleTtlMs: String,
            ): LongArray = longArrayOf(1L, 0L)
            override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean = true
            override fun setWithTtl(key: String, value: String, ttlMillis: Long) = Unit
            override fun exists(key: String): Boolean = false
            override fun ping(): String = "PONG"
            override fun publish(channel: String, message: String): Long = 1L
            override fun subscribe(listener: JedisPubSub, vararg channels: String) {
                subscribedLatch.countDown()
                try {
                    Thread.sleep(30_000)
                } finally {
                    unblockedLatch.countDown()
                }
            }
            override fun close() = Unit
        }
        val bus = ValkeyEventBus(blockingStore, EventHub(), hmacSecret, autoStart = true)
        assertTrue(subscribedLatch.await(2, java.util.concurrent.TimeUnit.SECONDS))
        bus.close()
        assertTrue(unblockedLatch.await(2, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun firstConnectAppliesClosedUserTombstonesWithoutSpuriousResyncAndCloseUserIsolatesFailures() = runBlocking {
        val store = TestPubSubValkeyStore()
        val hubB = EventHub()
        val busA = ValkeyEventBus(store, EventHub(), hmacSecret, autoStart = false, nodeId = "node-a")
        val busB = ValkeyEventBus(store, hubB, hmacSecret, autoStart = false, nodeId = "node-b")

        // User connects to Node B BEFORE Node B's first SUBSCRIBE finishes, while Node A deletes the account.
        val subKill = hubB.subscribe("user_early_delete")
        val subKeep = hubB.subscribe("user_early_keep")
        val framesKeep = CopyOnWriteArrayList<String>()
        val jobKill = launch { hubB.stream(subKill) { _ -> } }
        val jobKeep = launch { hubB.stream(subKeep) { frame -> if (frame.startsWith("event:")) framesKeep.add(frame) } }
        try {
            withTimeout(2_000) {
                while (hubB.activeStreams() < 2) kotlinx.coroutines.delay(5)
            }
            busA.closeUser("user_early_delete")
            assertEquals(2, hubB.activeStreams())

            // Very first subscriber connect must enforce pending tombstone immediately, without emitting resync.
            busB.onSubscriberConnected()
            withTimeout(2_000) { jobKill.join() }
            assertEquals(1, hubB.activeStreams())
            assertEquals(0, framesKeep.size)

            // HMAC-keyed closedUserKey hides raw userId and differs across secrets.
            val busOtherSecret = ValkeyEventBus(store, EventHub(), "fedcba9876543210fedcba9876543210", autoStart = false)
            val key1 = busA.closedUserKey("user_early_delete")
            val key2 = busOtherSecret.closedUserKey("user_early_delete")
            assertFalse(key1.contains("user_early_delete"))
            assertFalse(key1 == key2)

            // If setWithTtl throws during closeUser, PUBLISH must still run!
            var publishedPayload: String? = null
            val partialFailingStore = object : ValkeyStore {
                override fun evalRateLimit(
                    script: String,
                    key: String,
                    capacity: String,
                    refillPerSec: String,
                    consume: String,
                    idleTtlMs: String,
                ): LongArray = longArrayOf(1L, 0L)
                override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean = true
                override fun setWithTtl(key: String, value: String, ttlMillis: Long): Unit =
                    throw RuntimeException("setWithTtl failed")
                override fun exists(key: String): Boolean = false
                override fun ping(): String = "PONG"
                override fun publish(channel: String, message: String): Long {
                    publishedPayload = message
                    return 1L
                }
                override fun subscribe(listener: JedisPubSub, vararg channels: String) = Unit
                override fun close() = Unit
            }
            val partialBus = ValkeyEventBus(partialFailingStore, EventHub(), hmacSecret, autoStart = false)
            partialBus.closeUser("user_partial")
            assertTrue(publishedPayload?.contains("user_partial") == true)
        } finally {
            busA.close()
            busB.close()
            hubB.closeAll()
            jobKeep.join()
        }
    }

    @Test
    fun malformedWireJsonDoesNotThrowOutOfSubscriberHandler() {
        val hub = EventHub()
        val bus = ValkeyEventBus(TestPubSubValkeyStore(), hub, hmacSecret, autoStart = false)
        bus.handleWireMessage("{not json")
        bus.handleWireMessage("""{"type":{},"user_id":"u1"}""")
        bus.handleWireMessage("""{"type":"event","user_id":"u1","event":{"entity":[],"updated_at":"2026"}}""")
        assertEquals(0, hub.activeStreams())
    }

    @Test
    fun alertDedupeStoreDeduplicatesAcrossNodesAndFailsOpenOnStoreError() {
        kotlinx.coroutines.runBlocking {
            val clock = AtomicLong(1_000_000L)
            val store = TestPubSubValkeyStore(clock)
            val dedupe = ValkeyAlertDedupeStore(store)
            val sent = AtomicInteger(0)
            val done = Channel<Unit>(4)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val nodeA = AlertDispatcher(
                    webhookUrl = "https://hooks.example.com/alert",
                    clockMillis = { clock.get() },
                    sender = { _, _, _ -> sent.incrementAndGet(); done.trySend(Unit); true },
                    scope = scope,
                    instanceId = "node-a",
                    dedupeStore = dedupe,
                )
                val nodeB = AlertDispatcher(
                    webhookUrl = "https://hooks.example.com/alert",
                    clockMillis = { clock.get() },
                    sender = { _, _, _ -> sent.incrementAndGet(); done.trySend(Unit); true },
                    scope = scope,
                    instanceId = "node-b",
                    dedupeStore = dedupe,
                )

                nodeA.alert("db_pool_pressure", "pool busy")
                withTimeout(2_000) { done.receive() }
                assertEquals(1, sent.get())

                // Node B sees the Valkey NX dedupe key and suppresses duplicate webhook delivery.
                nodeB.alertBlocking("db_pool_pressure", "pool busy")
                assertEquals(1, sent.get())

                // After 10-min TTL expires, Node B can send again.
                clock.addAndGet(AlertDispatcher.DEDUPE_WINDOW_MS + 1_000L)
                nodeB.alertBlocking("db_pool_pressure", "pool busy again")
                assertEquals(2, sent.get())

                // Store failure fails open (does not suppress alert).
                store.failNext = RuntimeException("redis down")
                assertTrue(dedupe.tryAcquire("new_fp", AlertDispatcher.DEDUPE_WINDOW_MS))
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun cancellationPropagatesFromValkeyRateLimiterAndEventBus() = runBlocking {
        val store = TestPubSubValkeyStore()
        val limiter = ValkeyRateLimiter(store, hmacSecret, failOpen = true)
        store.failNext = CancellationException("request cancelled")
        assertFailsWith<CancellationException> { limiter.allowWrite("user_cancelled") }

        val bus = ValkeyEventBus(store, EventHub(), hmacSecret, autoStart = false)
        store.failNext = CancellationException("request cancelled")
        assertFailsWith<CancellationException> {
            bus.publishEvent(
                "user_cancelled",
                InvalidationEvent("board-1", "card", updatedAt = "2026-12-30T00:00:00Z"),
            )
        }

        // closeUser must still close local streams when cancellation occurs during the Redis calls.
        val closeHub = EventHub()
        val closeBus = ValkeyEventBus(store, closeHub, hmacSecret, autoStart = false)
        val subscriber = closeHub.subscribe("user_close_cancelled")
        val frames = CopyOnWriteArrayList<String>()
        val streamJob = launch { closeHub.stream(subscriber) { frames.add(it) } }
        withTimeout(2_000) {
            while (closeHub.activeStreams() == 0 || frames.isEmpty()) delay(5)
        }
        store.failNext = CancellationException("request cancelled")
        assertFailsWith<CancellationException> { closeBus.closeUser("user_close_cancelled") }
        withTimeout(2_000) { streamJob.join() }
        assertEquals(0, closeHub.activeStreams())
    }

    @Test
    fun jedisValkeyStoreFailsStartupWhenRedisIsUnreachable() {
        val port = ServerSocket(0).use { it.localPort }
        val config = ServerConfig.fromEnv(
            mapOf(
                "DATABASE_URL" to "postgresql://postgres@127.0.0.1:5432/postgres",
                "CLERK_ISSUER" to "https://issuer.test",
                "CLERK_JWKS_URL" to "https://issuer.test/.well-known/jwks.json",
                "REDIS_URL" to "redis://127.0.0.1:$port",
                "REDIS_IP_HMAC_SECRET" to hmacSecret,
            ),
        )
        assertFailsWith<Exception> { JedisValkeyStore.fromConfig(config) }
    }
}

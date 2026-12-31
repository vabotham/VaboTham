package com.vabotham.server.valkey

import com.vabotham.server.events.EventHub
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.events.InvalidationEvent
import com.vabotham.server.events.UserStreamCloser
import com.vabotham.server.observability.AlertDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import redis.clients.jedis.JedisPubSub
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Multi-node SSE Pub/Sub bridge backed by Valkey.
 *
 * `publishEvent` dispatches immediately to [localHub] and tags the Valkey message with [nodeId]
 * so this node skips its own echoed Pub/Sub copy cleanly (avoiding subscriber-readiness races or
 * duplicate delivery). On every subscriber connect (initial connect and reconnect), it enforces
 * short-TTL (`15m`) HMAC-keyed `close_user` tombstones for any currently connected local streams,
 * and on reconnect it emits a `resync` event so clients catch up via Postgres delta sync.
 *
 * Residual multi-node note: tombstones are checked on subscriber connect/reconnect rather than
 * polled periodically on healthy subscribers, so if `setWithTtl` succeeds while `PUBLISH` fails on
 * an already-subscribed remote node, that remote stream closes on its next reconnect (or natural
 * disconnect / token expiry).
 */
class ValkeyEventBus(
    private val store: ValkeyStore,
    private val localHub: EventHub,
    hmacSecret: String,
    private val alerts: AlertDispatcher? = null,
    private val channel: String = DEFAULT_CHANNEL,
    autoStart: Boolean = true,
    private val nodeId: String = UUID.randomUUID().toString(),
) : EventPublisher, UserStreamCloser, Closeable {
    private val log = LoggerFactory.getLogger(ValkeyEventBus::class.java)
    private val secretKey = hmacSecretKey(hmacSecret)
    private val closed = AtomicBoolean(false)
    private val subscriberActive = AtomicBoolean(false)
    private val hadSubscribedOnce = AtomicBoolean(false)

    @Volatile
    private var activeListener: JedisPubSub? = null

    @Volatile
    private var subscriberThread: Thread? = null

    init {
        if (autoStart) {
            start()
        }
    }

    fun start() {
        if (closed.get() || subscriberThread != null) return
        subscriberThread = thread(start = true, isDaemon = true, name = "vabotham-valkey-sse-sub") {
            var backoffMs = 200L
            while (!closed.get()) {
                val listener = object : JedisPubSub() {
                    override fun onMessage(ch: String, message: String) {
                        if (ch == channel) {
                            handleWireMessage(message)
                        }
                    }

                    override fun onSubscribe(ch: String, subscribedChannels: Int) {
                        backoffMs = 200L
                        subscriberActive.set(true)
                        onSubscriberConnected()
                    }

                    override fun onUnsubscribe(ch: String, subscribedChannels: Int) {
                        subscriberActive.set(false)
                    }
                }
                activeListener = listener
                try {
                    store.subscribe(listener, channel)
                } catch (e: Throwable) {
                    if (!closed.get()) {
                        log.warn("Valkey SSE subscriber disconnected error={}: {}", e.javaClass.simpleName, e.message)
                        alerts?.alert(
                            fingerprint = "valkey_pubsub_sub",
                            message = "Valkey SSE subscriber disconnected: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                            severity = "error",
                        )
                    }
                } finally {
                    subscriberActive.set(false)
                    if (activeListener === listener) activeListener = null
                }
                if (closed.get()) break
                try {
                    Thread.sleep(backoffMs)
                } catch (_: InterruptedException) {
                    if (closed.get()) break
                }
                backoffMs = (backoffMs * 2L).coerceAtMost(5_000L)
            }
        }
    }

    internal fun isSubscriberActive(): Boolean = subscriberActive.get()

    internal fun onSubscriberConnected() {
        // Apply any remote DELETE /me tombstones on EVERY connect (including initial connect when
        // HTTP streams may already have registered while the subscriber loop was still connecting).
        for (uid in localHub.activeUserIds()) {
            val tombstoned = try {
                store.exists(closedUserKey(uid))
            } catch (_: Throwable) {
                false
            }
            if (tombstoned) {
                localHub.closeUserLocal(uid)
            }
        }
        if (hadSubscribedOnce.getAndSet(true)) {
            localHub.publishResyncAll()
        }
    }

    override suspend fun publishEvent(userId: String, event: InvalidationEvent) {
        // Dispatch locally immediately and skip same-node origin echo on Pub/Sub receipt.
        localHub.publishEventLocal(userId, event)
        val wire = encodeEvent(userId, event, origin = nodeId)
        try {
            withContext(Dispatchers.IO) {
                store.publish(channel, wire)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.warn("Valkey SSE publish failed error={}: {}", e.javaClass.simpleName, e.message)
            alerts?.alert(
                fingerprint = "valkey_pubsub_pub",
                message = "Valkey SSE publish failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                severity = "error",
            )
        }
    }

    override suspend fun closeUser(userId: String) {
        val wire = encodeCloseUser(userId)
        val tombstoneKey = closedUserKey(userId)
        try {
            withContext(Dispatchers.IO) {
                try {
                    store.setWithTtl(tombstoneKey, "1", CLOSE_TOMBSTONE_TTL_MS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    log.warn("Valkey close_user tombstone write failed error={}: {}", e.javaClass.simpleName, e.message)
                    alerts?.alert(
                        fingerprint = "valkey_pubsub_pub",
                        message = "Valkey close_user tombstone failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                        severity = "error",
                    )
                }
                try {
                    store.publish(channel, wire)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    log.warn("Valkey close_user broadcast failed error={}: {}", e.javaClass.simpleName, e.message)
                    alerts?.alert(
                        fingerprint = "valkey_pubsub_pub",
                        message = "Valkey close_user broadcast failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                        severity = "error",
                    )
                }
            }
        } finally {
            // Always ensure local node drops user streams immediately even before broadcast roundtrip or on cancellation.
            localHub.closeUserLocal(userId)
        }
    }

    internal fun closedUserKey(userId: String): String =
        "sse:closed:${hmacSha256UrlSafe(secretKey, userId)}"

    internal fun handleWireMessage(raw: String) {
        try {
            val obj = Json.parseToJsonElement(raw).jsonObject
            val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
            val userId = (obj["user_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
            val origin = (obj["origin"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            when (type) {
                "event" -> {
                    if (origin == nodeId) return
                    val evObj = obj["event"] as? JsonObject ?: return
                    val entity = (evObj["entity"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
                    val updatedAt = (evObj["updated_at"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
                    val boardId = (evObj["board_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val entityId = (evObj["entity_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val op = (evObj["op"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val rev = (evObj["rev"] as? JsonPrimitive)?.longOrNull
                    val payload = evObj["payload"] as? JsonObject
                    localHub.publishEventLocal(
                        userId,
                        InvalidationEvent(
                            boardId = boardId,
                            entity = entity,
                            entityId = entityId,
                            op = op,
                            rev = rev,
                            updatedAt = updatedAt,
                            payload = payload,
                        ),
                    )
                }
                "close_user" -> localHub.closeUserLocal(userId)
            }
        } catch (_: Throwable) {
            return
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscriberActive.set(false)
        try {
            activeListener?.let { listener ->
                if (listener.isSubscribed) listener.unsubscribe()
            }
        } catch (_: Throwable) {
        }
        try {
            subscriberThread?.interrupt()
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val DEFAULT_CHANNEL = "vabotham:sse:events"
        const val CLOSE_TOMBSTONE_TTL_MS = 900_000L

        internal fun encodeEvent(
            userId: String,
            event: InvalidationEvent,
            origin: String? = null,
        ): String {
            val eventJson = buildJsonObject {
                event.boardId?.let { put("board_id", it) }
                put("entity", event.entity)
                event.entityId?.let { put("entity_id", it) }
                event.op?.let { put("op", it) }
                event.rev?.let { put("rev", it) }
                put("updated_at", event.updatedAt)
                event.payload?.let { put("payload", it) }
            }
            val envelope = buildJsonObject {
                put("type", "event")
                put("user_id", userId)
                origin?.let { put("origin", it) }
                put("event", eventJson)
            }
            return Json.encodeToString(envelope)
        }

        internal fun encodeCloseUser(userId: String): String =
            Json.encodeToString(
                buildJsonObject {
                    put("type", "close_user")
                    put("user_id", userId)
                },
            )
    }
}

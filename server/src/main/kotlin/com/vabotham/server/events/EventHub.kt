package com.vabotham.server.events

import com.vabotham.core.UtcTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class InvalidationEvent(
    val boardId: String?,
    val entity: String,
    val entityId: String? = null,
    val op: String? = null,
    val rev: Long? = null,
    val updatedAt: String,
    val payload: JsonObject? = null,
)

/**
 * Per-user in-memory SSE invalidation hub:
 * max 8 streams/user (oldest evicted), queue capacity 256 -> overflow resync event,
 * 15s keepalive `: ping`, handshake `: connected`, post-commit publish only via callers.
 */
class EventHub(
    private val nowUtcIso: () -> String = { UtcTime.nowUtcIso() },
    private val pingIntervalMillis: Long = 15_000L,
    private val queueCapacity: Int = 256,
    private val maxStreamsPerUser: Int = 8,
) : EventPublisher, UserStreamCloser {
    class Subscriber internal constructor(
        internal val userId: String,
        internal val subId: Long,
        internal val channel: Channel<InvalidationEvent>,
    ) {
        internal val overflowed = AtomicBoolean(false)
        internal val closed = AtomicBoolean(false)

        @Volatile
        internal var streamJob: Job? = null
    }

    private val lock = Any()
    private val subscribers = LinkedHashMap<String, MutableList<Subscriber>>()
    private val nextId = AtomicLong(0L)

    fun subscribe(userId: String): Subscriber {
        val subscriber = Subscriber(userId, nextId.incrementAndGet(), Channel(queueCapacity))
        var evicted: Subscriber? = null
        synchronized(lock) {
            val list = subscribers.getOrPut(userId) { ArrayList() }
            if (list.size >= maxStreamsPerUser) {
                evicted = list.removeAt(0)
            }
            list.add(subscriber)
        }
        evicted?.let { closeSubscriber(it) }
        return subscriber
    }

    fun unsubscribe(subscriber: Subscriber) {
        synchronized(lock) {
            val list = subscribers[subscriber.userId]
            if (list != null) {
                list.removeAll { it.subId == subscriber.subId }
                if (list.isEmpty()) subscribers.remove(subscriber.userId)
            }
        }
        subscriber.streamJob = null
        subscriber.closed.set(true)
        subscriber.channel.close()
    }

    private fun closeSubscriber(subscriber: Subscriber) {
        subscriber.closed.set(true)
        subscriber.channel.close()
        subscriber.streamJob?.cancel()
    }

    override suspend fun publishEvent(userId: String, event: InvalidationEvent) =
        publishEventLocal(userId, event)

    internal fun publishEventLocal(userId: String, event: InvalidationEvent) {
        val targets: List<Subscriber>
        synchronized(lock) {
            targets = subscribers[userId]?.toList() ?: return
        }
        for (subscriber in targets) {
            if (!subscriber.closed.get()) {
                val result = subscriber.channel.trySend(event)
                if (result.isFailure) subscriber.overflowed.set(true)
            }
        }
    }

    /**
     * Streams SSE frames via [write] until the subscriber is closed/unsubscribed or the coroutine is cancelled.
     * Callers should write+flush each frame.
     */
    suspend fun stream(
        subscriber: Subscriber,
        pingInterval: Long = pingIntervalMillis,
        write: suspend (String) -> Unit,
    ) {
        subscriber.streamJob = currentCoroutineContext()[Job]
        try {
            if (!writeFrame(subscriber, ": connected\n\n", write)) return
            while (!subscriber.closed.get()) {
                val received = withTimeoutOrNull(pingInterval) {
                    subscriber.channel.receiveCatching()
                }
                if (subscriber.closed.get()) break
                if (received == null) {
                    if (!writeFrame(subscriber, ": ping\n\n", write)) break
                    continue
                }
                val first = received.getOrNull() ?: break
                if (!writeFrame(subscriber, formatEvent(first), write)) break
                while (!subscriber.closed.get()) {
                    val next = subscriber.channel.tryReceive().getOrNull() ?: break
                    if (!writeFrame(subscriber, formatEvent(next), write)) break
                }
                if (subscriber.closed.get()) break
                if (subscriber.overflowed.getAndSet(false)) {
                    val resync = InvalidationEvent(
                        boardId = null,
                        entity = "resync",
                        op = "resync",
                        updatedAt = nowUtcIso(),
                    )
                    if (!writeFrame(subscriber, formatEvent(resync), write)) break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            subscriber.streamJob = null
            unsubscribe(subscriber)
        }
    }

    private suspend fun writeFrame(
        subscriber: Subscriber,
        frame: String,
        write: suspend (String) -> Unit,
    ): Boolean {
        if (subscriber.closed.get()) return false
        return try {
            write(frame)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            subscriber.closed.set(true)
            false
        }
    }

    private fun formatEvent(event: InvalidationEvent): String {
        val payload = buildJsonObject {
            put("board_id", event.boardId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("entity", JsonPrimitive(event.entity))
            event.entityId?.let { put("entity_id", JsonPrimitive(it)) }
            event.op?.let { put("op", JsonPrimitive(it)) }
            event.rev?.let { put("rev", JsonPrimitive(it)) }
            put("updated_at", JsonPrimitive(event.updatedAt))
            event.payload?.let { put("payload", it) }
        }
        return "event: invalidate\ndata: $payload\n\n"
    }

    override suspend fun closeUser(userId: String) =
        closeUserLocal(userId)

    internal fun closeUserLocal(userId: String) {
        val list: List<Subscriber>
        synchronized(lock) {
            list = subscribers.remove(userId) ?: emptyList()
        }
        for (subscriber in list) {
            closeSubscriber(subscriber)
        }
    }

    fun closeAll() {
        val all: List<Subscriber>
        synchronized(lock) {
            all = subscribers.values.flatten()
            subscribers.clear()
        }
        for (subscriber in all) {
            closeSubscriber(subscriber)
        }
    }

    fun activeUsers(): Int = synchronized(lock) { subscribers.size }

    fun activeStreams(): Int = synchronized(lock) { subscribers.values.sumOf { it.size } }

    internal fun activeUserIds(): List<String> = synchronized(lock) { subscribers.keys.toList() }

    internal fun publishResyncAll() {
        val userIds = activeUserIds()
        if (userIds.isEmpty()) return
        val resync = InvalidationEvent(
            boardId = null,
            entity = "resync",
            updatedAt = nowUtcIso(),
        )
        for (uid in userIds) {
            publishEventLocal(uid, resync)
        }
    }
}

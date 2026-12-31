package com.vabotham.server.events

import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private suspend fun EventHub.publishTestEvent(
    userId: String,
    boardId: String,
    entity: String,
    updatedAt: String = "t",
) {
    publishEvent(
        userId,
        InvalidationEvent(
            boardId = boardId.ifEmpty { null },
            entity = entity,
            updatedAt = updatedAt,
        ),
    )
}

class EventHubTest {
    @Test
    fun streamWireFormatUserIsolationAndCloseAll() = runBlocking {
        val hub = EventHub(nowUtcIso = { "2026-12-24T12:00:00Z" })
        val subA = hub.subscribe("user-a")
        val subB = hub.subscribe("user-b")
        val framesA = CopyOnWriteArrayList<String>()
        val framesB = CopyOnWriteArrayList<String>()
        val jobA = launch { hub.stream(subA) { framesA.add(it) } }
        val jobB = launch { hub.stream(subB) { framesB.add(it) } }
        withTimeout(2_000) { while (framesA.isEmpty() || framesB.isEmpty()) delay(5) }
        assertEquals(": connected\n\n", framesA.first())
        assertEquals(": connected\n\n", framesB.first())

        hub.publishTestEvent("user-a", "board-1", "card", "2026-12-24T12:00:00Z")
        hub.publishTestEvent("user-b", "", "resync", "2026-12-24T12:00:00Z")
        withTimeout(2_000) { while (framesA.size < 2 || framesB.size < 2) delay(5) }
        assertEquals(
            "event: invalidate\ndata: {\"board_id\":\"board-1\",\"entity\":\"card\",\"updated_at\":\"2026-12-24T12:00:00Z\"}\n\n",
            framesA[1],
        )
        assertEquals(
            "event: invalidate\ndata: {\"board_id\":null,\"entity\":\"resync\",\"updated_at\":\"2026-12-24T12:00:00Z\"}\n\n",
            framesB[1],
        )
        delay(50)
        assertEquals(2, framesA.size)
        assertEquals(2, framesB.size)

        hub.closeAll()
        withTimeout(2_000) { listOf(jobA, jobB).joinAll() }
        assertEquals(0, hub.activeUsers())
    }

    @Test
    fun maxEightStreamsPerUserEvictsOldest() = runBlocking {
        val hub = EventHub(nowUtcIso = { "t" })
        val subscribers = (1..8).map { hub.subscribe("u") }
        val frames = subscribers.map { CopyOnWriteArrayList<String>() }
        val jobs = subscribers.mapIndexed { index, subscriber ->
            launch { hub.stream(subscriber) { frames[index].add(it) } }
        }
        withTimeout(2_000) { while (frames.any { it.isEmpty() }) delay(5) }
        val ninth = hub.subscribe("u")
        assertTrue(subscribers.first().closed.get())
        assertFalse(subscribers[1].closed.get())
        assertFalse(ninth.closed.get())
        withTimeout(2_000) { jobs.first().join() }
        hub.publishTestEvent("u", "board-after-evict", "card")
        withTimeout(2_000) { while (frames.drop(1).any { it.none { f -> f.contains("board-after-evict") } }) delay(5) }
        assertTrue(frames.first().none { it.contains("board-after-evict") })
        hub.closeAll()
        withTimeout(2_000) { jobs.drop(1).joinAll() }
        assertTrue(ninth.closed.get())
    }

    @Test
    fun closeAllDropsBufferedEventsAndWriteFailureCleansUp() = runBlocking {
        val hub = EventHub(nowUtcIso = { "t" })
        val buffered = hub.subscribe("u")
        repeat(3) { i -> hub.publishTestEvent("u", "b$i", "card") }
        hub.closeAll()
        val frames = CopyOnWriteArrayList<String>()
        val job = launch { hub.stream(buffered) { frames.add(it) } }
        withTimeout(2_000) { job.join() }
        assertTrue(frames.isEmpty())

        val failing = hub.subscribe("u2")
        val failed = launch {
            hub.stream(failing) { throw java.io.IOException("client gone") }
        }
        withTimeout(2_000) { failed.join() }
        assertEquals(0, hub.activeUsers())
    }

    @Test
    fun queueOverflowEmitsResyncAfterDrainedEvents() = runBlocking {
        val hub = EventHub(nowUtcIso = { "t" }, queueCapacity = 4)
        val subscriber = hub.subscribe("u")
        repeat(6) { i -> hub.publishTestEvent("u", "b$i", "card") }
        val frames = CopyOnWriteArrayList<String>()
        val job = launch { hub.stream(subscriber) { frames.add(it) } }
        withTimeout(2_000) { while (frames.none { it.contains("\"entity\":\"resync\"") }) delay(5) }
        val events = frames.filter { it.startsWith("event:") }
        assertEquals(5, events.size)
        assertTrue(events.last().contains("\"board_id\":null"))
        assertTrue(events.last().contains("\"entity\":\"resync\""))
        hub.closeAll()
        withTimeout(2_000) { job.join() }
    }

    @Test
    fun emitsPingKeepAliveAndCancellationCleansUp() = runBlocking {
        val hub = EventHub(nowUtcIso = { "t" }, pingIntervalMillis = 50)
        val subscriber = hub.subscribe("u")
        val frames = CopyOnWriteArrayList<String>()
        val job = launch { hub.stream(subscriber) { frames.add(it) } }
        withTimeout(2_000) { while (frames.none { it == ": ping\n\n" }) delay(5) }
        assertTrue(frames.contains(": ping\n\n"))
        job.cancel()
        withTimeout(2_000) { job.join() }
        assertEquals(0, hub.activeUsers())
    }
}

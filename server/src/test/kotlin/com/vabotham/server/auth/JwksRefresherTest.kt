package com.vabotham.server.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.Flow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JwksRefresherTest {
    private fun validJwks(kid: String = TEST_KID_1): String = TestJwt.jwksJson(TestKeys.key1, kid)

    @Test
    fun refreshCachesSnapshotAndTtlBoundary() = runBlocking {
        var now = 1_000L
        var fetches = 0
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/.well-known/jwks.json",
            fetcher = { fetches++; validJwks() },
            clock = { now },
        )
        assertTrue(verifier.needsRefresh(now))
        assertTrue(refresher.refresh())
        assertEquals(1, fetches)
        val snapshot = assertNotNull(verifier.loadSnapshot())
        assertEquals(1_000L, snapshot.fetchedEpochSecs)
        assertEquals(setOf(TEST_KID_1), snapshot.keysByKid.keys)
        assertFalse(verifier.needsRefresh(now + 599))
        assertTrue(verifier.needsRefresh(now + 600))
        now += 600
        assertTrue(refresher.refresh())
        assertEquals(2, fetches)
        assertEquals(1_600L, verifier.loadSnapshot()?.fetchedEpochSecs)
    }

    @Test
    fun failureSetsTenSecondBackoffAndKeepsOldSnapshot() = runBlocking {
        var now = 100L
        var fail = true
        var fetches = 0
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = {
                fetches++
                if (fail) throw JwksFetchException("boom") else validJwks()
            },
            clock = { now },
        )
        assertFalse(refresher.refresh())
        assertEquals(1, fetches)
        assertNull(verifier.loadSnapshot())
        now = 109L
        assertFalse(refresher.refresh())
        assertEquals(1, fetches)
        now = 110L
        fail = false
        assertTrue(refresher.refresh())
        assertEquals(2, fetches)
        assertNotNull(verifier.loadSnapshot())
        // Success clears backoff; a later explicit refresh is allowed immediately.
        assertTrue(refresher.refresh())
        assertEquals(3, fetches)
    }

    @Test
    fun unknownKidCooldownIsFifteenSecondsButTtlRefreshNotBlocked() = runBlocking {
        var now = 1_000L
        var fetches = 0
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = { fetches++; validJwks() },
            clock = { now },
        )
        assertTrue(refresher.refresh(isUnknownKid = true))
        assertEquals(1, fetches)
        assertFalse(refresher.refresh(isUnknownKid = true))
        assertEquals(1, fetches)
        now = 1_005L
        assertTrue(refresher.refresh(isUnknownKid = false))
        assertEquals(2, fetches)
        now = 1_014L
        assertFalse(refresher.refresh(isUnknownKid = true))
        assertEquals(2, fetches)
        now = 1_015L
        assertTrue(refresher.refresh(isUnknownKid = true))
        assertEquals(3, fetches)
    }

    @Test
    fun singleFlightSharesOneFetchWithMax128Waiters() = runBlocking {
        val gate = CompletableDeferred<String>()
        var fetches = 0
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = {
                fetches++
                gate.await()
            },
            clock = { 500L },
        )
        val total = 140
        val results = arrayOfNulls<Boolean>(total)
        val jobs = (0 until total).map { index ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                results[index] = refresher.refresh()
            }
        }
        assertEquals(1, fetches)
        assertEquals(JwksRefresher.MAX_PENDING_WAITERS, jobs.count { it.isActive })
        gate.complete(validJwks())
        jobs.joinAll()
        assertEquals(1, fetches)
        assertEquals(
            JwksRefresher.MAX_PENDING_WAITERS,
            results.take(JwksRefresher.MAX_PENDING_WAITERS).count { it == true },
        )
        assertEquals(
            total - JwksRefresher.MAX_PENDING_WAITERS,
            results.drop(JwksRefresher.MAX_PENDING_WAITERS).count { it == false },
        )
        assertNotNull(verifier.loadSnapshot())
        Unit
    }

    @Test
    fun initiatingCallerCancellationDoesNotCancelSharedRefresh() = runBlocking {
        val gate = CompletableDeferred<String>()
        var fetches = 0
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = {
                fetches++
                gate.await()
            },
            clock = { 500L },
        )
        val leader = launch(start = CoroutineStart.UNDISPATCHED) { refresher.refresh() }
        assertEquals(1, fetches)
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { refresher.refresh() }
        leader.cancelAndJoin()
        assertNull(verifier.loadSnapshot())
        gate.complete(validJwks())
        assertTrue(waiter.await())
        assertEquals(1, fetches)
        assertNotNull(verifier.loadSnapshot())
    }

    @Test
    fun parseFailureDoesNotReplaceExistingSnapshot() = runBlocking {
        var body = validJwks()
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = { body },
            clock = { 42L },
        )
        assertTrue(refresher.refresh())
        val first = verifier.loadSnapshot()
        body = "not-json"
        assertFalse(refresher.refresh())
        assertEquals(first, verifier.loadSnapshot())
    }

    @Test
    fun beginShutdownRejectsRefreshAndReleasesWaiters() = runBlocking {
        val gate = CompletableDeferred<String>()
        val verifier = JwtVerifier(TEST_ISSUER)
        val refresher = JwksRefresher(
            verifier = verifier,
            jwksUrl = "https://issuer.test/jwks.json",
            fetcher = { gate.await() },
            clock = { 1L },
        )
        val leader = launch(start = CoroutineStart.UNDISPATCHED) { refresher.refresh() }
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) { refresher.refresh() }
        refresher.beginShutdown()
        gate.complete(validJwks())
        leader.join()
        waiter.join()
        assertNull(verifier.loadSnapshot())
        assertFalse(refresher.refresh())
    }

    @Test
    fun boundedBodySubscriberCancelsOnOverflowAndAcceptsExactLimit() {
        lateinit var subscriber: BoundedByteArraySubscriber
        var requested = 0L
        var cancelled = 0
        val subscription = object : Flow.Subscription {
            override fun request(n: Long) {
                requested = n
            }

            override fun cancel() {
                cancelled++
                // Simulate a publisher racing a completion callback after cancellation.
                subscriber.onComplete()
            }
        }
        subscriber = BoundedByteArraySubscriber(maxBytes = 8)
        subscriber.onSubscribe(subscription)
        assertEquals(Long.MAX_VALUE, requested)
        subscriber.onNext(listOf(ByteBuffer.wrap(ByteArray(8) { 1 })))
        subscriber.onNext(listOf(ByteBuffer.wrap(ByteArray(1) { 2 })))
        val failed = subscriber.getBody().toCompletableFuture()
        assertTrue(failed.isCompletedExceptionally)
        assertEquals(1, cancelled)
        val error = assertFailsWith<ExecutionException> { failed.get() }.cause
        assertTrue(error is JwksFetchException)
        assertEquals("JWKS response exceeded max allowed size", error.message)

        val exact = BoundedByteArraySubscriber(maxBytes = 4)
        exact.onSubscribe(object : Flow.Subscription {
            override fun request(n: Long) = Unit
            override fun cancel() = error("must not cancel exact-limit body")
        })
        exact.onNext(listOf(ByteBuffer.wrap(byteArrayOf(1, 2)), ByteBuffer.wrap(byteArrayOf(3, 4))))
        exact.onComplete()
        assertTrue(exact.getBody().toCompletableFuture().get().contentEquals(byteArrayOf(1, 2, 3, 4)))
        assertEquals(256 * 1024, HttpJwksFetcher.MAX_JWKS_BYTES)
    }

    @Test
    fun httpFetcherFetchesJsonAndValidatesStatusSizeAndTimeout() = runBlocking {
        val jwks = validJwks()
        val server = MockJwksServer(jwks)
        try {
            val fetcher = HttpJwksFetcher(timeout = Duration.ofSeconds(2))
            assertEquals(jwks, fetcher.fetch(server.url))
            assertEquals(setOf(TEST_KID_1), JwksParser.parse(fetcher.fetch(server.url)).keys)

            val bodySize = jwks.toByteArray(Charsets.UTF_8).size
            val exactLimit = HttpJwksFetcher(timeout = Duration.ofSeconds(2), maxBytes = bodySize)
            assertEquals(jwks, exactLimit.fetch(server.url))
            val oneTooSmall = HttpJwksFetcher(timeout = Duration.ofSeconds(2), maxBytes = bodySize - 1)
            val boundaryError = assertFailsWith<JwksFetchException> { oneTooSmall.fetch(server.url) }
            assertEquals("JWKS response exceeded max allowed size", boundaryError.message)

            server.status = 503
            val statusError = assertFailsWith<JwksFetchException> { fetcher.fetch(server.url) }
            assertEquals("JWKS host returned non-200 status", statusError.message)

            server.status = 200
            val tinyMax = HttpJwksFetcher(timeout = Duration.ofSeconds(2), maxBytes = 16)
            val sizeError = assertFailsWith<JwksFetchException> { tinyMax.fetch(server.url) }
            assertEquals("JWKS response exceeded max allowed size", sizeError.message)

            server.delayMillis = 500
            val fastTimeout = HttpJwksFetcher(timeout = Duration.ofMillis(100))
            val timeoutError = assertFailsWith<JwksFetchException> { fastTimeout.fetch(server.url) }
            assertEquals("JWKS fetch timed out", timeoutError.message)
        } finally {
            server.close()
        }
    }
}

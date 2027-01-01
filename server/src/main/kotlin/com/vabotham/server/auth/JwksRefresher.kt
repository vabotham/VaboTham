package com.vabotham.server.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.ByteBuffer
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Streams response bytes into memory up to [maxBytes], cancelling the HTTP body
 * subscription as soon as the limit would be exceeded.
 */
internal class BoundedByteArraySubscriber(
    private val maxBytes: Int,
) : HttpResponse.BodySubscriber<ByteArray> {
    private val result = CompletableFuture<ByteArray>()
    private val out = ByteArrayOutputStream()
    private var total = 0L
    private var subscription: Flow.Subscription? = null

    override fun getBody(): CompletionStage<ByteArray> = result

    override fun onSubscribe(subscription: Flow.Subscription) {
        this.subscription = subscription
        subscription.request(Long.MAX_VALUE)
    }

    override fun onNext(item: List<ByteBuffer>) {
        if (result.isDone) return
        for (buffer in item) {
            val remaining = buffer.remaining()
            if (total + remaining > maxBytes) {
                result.completeExceptionally(JwksFetchException("JWKS response exceeded max allowed size"))
                subscription?.cancel()
                out.reset()
                return
            }
            if (remaining > 0) {
                val bytes = ByteArray(remaining)
                buffer.get(bytes)
                out.write(bytes)
                total += remaining
            }
        }
    }

    override fun onError(throwable: Throwable) {
        if (!result.isDone) result.completeExceptionally(throwable)
    }

    override fun onComplete() {
        if (!result.isDone) result.complete(out.toByteArray())
    }
}

fun interface JwksFetcher {
    suspend fun fetch(url: String): String
}

class JwksFetchException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class HttpJwksFetcher(
    private val timeout: Duration = Duration.ofSeconds(5),
    private val maxBytes: Int = MAX_JWKS_BYTES,
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(timeout)
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
) : JwksFetcher {
    override suspend fun fetch(url: String): String {
        val request = try {
            HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .GET()
                .build()
        } catch (_: Exception) {
            throw JwksFetchException("invalid JWKS URL")
        }
        val future = client.sendAsync(
            request,
            HttpResponse.BodyHandler { BoundedByteArraySubscriber(maxBytes) },
        )
        val response = try {
            suspendCancellableCoroutine<HttpResponse<ByteArray>> { cont ->
                future.whenComplete { result, error ->
                    if (error != null) {
                        var cause: Throwable = error
                        while ((cause is CompletionException || cause is java.util.concurrent.ExecutionException) &&
                            cause.cause != null
                        ) {
                            cause = cause.cause!!
                        }
                        cont.resumeWithException(cause)
                    } else {
                        cont.resume(result)
                    }
                }
                cont.invokeOnCancellation { future.cancel(true) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: JwksFetchException) {
            throw e
        } catch (e: Throwable) {
            val message = when (e) {
                is HttpTimeoutException -> "JWKS fetch timed out"
                is java.util.concurrent.TimeoutException -> "JWKS fetch timed out"
                else -> "JWKS fetch failed"
            }
            throw JwksFetchException(message, e)
        }
        if (response.statusCode() != 200) {
            throw JwksFetchException("JWKS host returned non-200 status")
        }
        val body = response.body() ?: throw JwksFetchException("JWKS fetch failed")
        return body.toString(Charsets.UTF_8)
    }

    companion object {
        const val MAX_JWKS_BYTES = 256 * 1024
    }
}

/**
 * Single-flight JWKS cache refresher timings:
 * 10s fail backoff, 15s unknown-kid cooldown, max 128 pending waiters.
 */
class JwksRefresher(
    private val verifier: JwtVerifier,
    private val jwksUrl: String,
    private val fetcher: JwksFetcher = HttpJwksFetcher(),
    private val clock: () -> Long = { System.currentTimeMillis() / 1000L },
    private val onFailure: (String) -> Unit = {},
) {
    private val log = LoggerFactory.getLogger(JwksRefresher::class.java)
    private val lock = ReentrantLock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var refreshing = false
    private var shuttingDown = false
    private var nextRetryEpoch = 0L
    private var nextUnknownKidEpoch = 0L
    private val waiters = ArrayList<CompletableDeferred<Boolean>>()

    suspend fun refresh(isUnknownKid: Boolean = false): Boolean {
        val now = clock()
        var startFetch = false
        val waiter: CompletableDeferred<Boolean>
        lock.withLock {
            if (shuttingDown) return false
            if (now < nextRetryEpoch) return false
            if (isUnknownKid && now < nextUnknownKidEpoch) return false
            if (refreshing) {
                if (waiters.size >= MAX_PENDING_WAITERS) return false
                waiter = CompletableDeferred()
                waiters.add(waiter)
                return@withLock
            }
            refreshing = true
            if (isUnknownKid) nextUnknownKidEpoch = now + UNKNOWN_KID_COOLDOWN_SECS
            waiter = CompletableDeferred()
            waiters.add(waiter)
            startFetch = true
        }

        if (startFetch) {
            // Keep the shared fetch independent of the request coroutine that triggered it:
            // client disconnects must not cancel JWKS loading for every concurrent caller.
            scope.launch(start = CoroutineStart.UNDISPATCHED) { runRefresh() }
        }
        return try {
            waiter.await()
        } catch (e: CancellationException) {
            lock.withLock { waiters.remove(waiter) }
            throw e
        }
    }

    private suspend fun runRefresh() {
        var ok = false
        try {
            val body = fetcher.fetch(jwksUrl)
            val keys = JwksParser.parse(body)
            val shuttingDownNow = lock.withLock { shuttingDown }
            if (!shuttingDownNow) {
                verifier.updateJwks(JwksSnapshot(keysByKid = keys, fetchedEpochSecs = clock()))
                log.info("JWKS loaded ({} key(s))", keys.size)
                ok = true
            }
        } catch (e: CancellationException) {
            if (!lock.withLock { shuttingDown }) {
                log.warn("JWKS refresh cancelled")
                onFailure("JWKS refresh cancelled")
            }
        } catch (e: JwksParseException) {
            log.error("JWKS parse failed: {}", e.message)
            onFailure("JWKS parse failed: ${e.message.orEmpty()}")
        } catch (e: JwksFetchException) {
            log.error("JWKS fetch failed: {}", e.message)
            onFailure("JWKS fetch failed: ${e.message.orEmpty()}")
        } catch (_: Exception) {
            log.error("JWKS fetch failed")
            onFailure("JWKS fetch failed")
        }
        finishRefresh(ok)
    }

    fun beginShutdown() {
        val pending = lock.withLock {
            shuttingDown = true
            val copy = waiters.toList()
            waiters.clear()
            copy
        }
        for (waiter in pending) waiter.complete(false)
        scope.cancel()
    }

    private fun finishRefresh(ok: Boolean) {
        val pending: List<CompletableDeferred<Boolean>>
        lock.withLock {
            refreshing = false
            nextRetryEpoch = if (ok || shuttingDown) 0L else clock() + FAIL_BACKOFF_SECS
            pending = waiters.toList()
            waiters.clear()
        }
        for (waiter in pending) waiter.complete(ok)
    }

    companion object {
        const val FAIL_BACKOFF_SECS = 10L
        const val UNKNOWN_KID_COOLDOWN_SECS = 15L
        const val MAX_PENDING_WAITERS = 128
    }
}

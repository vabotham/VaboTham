@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

import com.vabotham.shared.data.SseTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Browser streaming fetch SSE transport using ReadableStream, because EventSource cannot
 * attach an Authorization: Bearer header and Ktor JS may buffer response bodies.
 */
class WebFetchSseTransport : SseTransport {
    override suspend fun streamLines(
        url: String,
        token: String,
        clientPlatform: String,
        appVersion: String,
        acceptLanguage: String,
        onConnected: suspend () -> Unit,
        onLine: suspend (String) -> Unit,
    ): Int = coroutineScope {
        val lines = Channel<String>(capacity = SSE_LINE_CHANNEL_CAPACITY)
        val status = CompletableDeferred<Int>()
        val ended = CompletableDeferred<Boolean>()
        var overflowed = false
        var streamId = 0
        streamId = jsOpenSse(
            url = url,
            token = token,
            clientPlatform = clientPlatform,
            appVersion = appVersion,
            acceptLanguage = acceptLanguage,
            onStatus = { code -> if (!status.isCompleted) status.complete(code) },
            onLine = { line ->
                val result = lines.trySend(line)
                if (!result.isSuccess && !result.isClosed) {
                    overflowed = true
                    lines.close()
                    if (!ended.isCompleted) ended.complete(true)
                    if (streamId > 0) {
                        try {
                            jsCancelSse(streamId)
                        } catch (_: Throwable) {
                        }
                    }
                }
            },
            onEnd = { failed ->
                lines.close()
                if (!ended.isCompleted) ended.complete(failed || overflowed)
            },
        )
        try {
            val httpStatus = status.await()
            if (httpStatus !in 200..299) {
                ended.await()
                if (httpStatus == 0) throw IllegalStateException("sse_network")
                return@coroutineScope httpStatus
            }
            onConnected()
            val consumer = launch {
                for (line in lines) {
                    onLine(line)
                }
            }
            val failed = ended.await()
            consumer.join()
            if (failed) throw IllegalStateException("sse_network")
            httpStatus
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            if (streamId > 0) {
                try {
                    jsCancelSse(streamId)
                } catch (_: Throwable) {
                }
            }
            lines.cancel()
        }
    }

    private companion object {
        const val SSE_LINE_CHANNEL_CAPACITY = 512
    }
}

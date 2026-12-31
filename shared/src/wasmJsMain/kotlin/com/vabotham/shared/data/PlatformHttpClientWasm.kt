@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig

actual fun createPlatformHttpClient(streaming: Boolean): HttpClient = HttpClient(Js) {
    install(HttpTimeout) {
        requestTimeoutMillis = if (streaming) HttpTimeoutConfig.INFINITE_TIMEOUT_MS else 25_000L
        connectTimeoutMillis = 10_000L
        socketTimeoutMillis = if (streaming) HttpTimeoutConfig.INFINITE_TIMEOUT_MS else 25_000L
    }
}

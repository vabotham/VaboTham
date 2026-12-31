package com.vabotham.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig

actual fun createPlatformHttpClient(streaming: Boolean): HttpClient = HttpClient(OkHttp) {
    install(HttpTimeout) {
        if (streaming) {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            connectTimeoutMillis = 10_000
        } else {
            requestTimeoutMillis = 25_000
            socketTimeoutMillis = 25_000
            connectTimeoutMillis = 10_000
        }
    }
}

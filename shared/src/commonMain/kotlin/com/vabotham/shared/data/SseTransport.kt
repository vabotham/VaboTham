package com.vabotham.shared.data

/**
 * Optional platform-native streaming transport for Server-Sent Events.
 *
 * The default Ktor client path is retained for Desktop/Android. The Web App supplies a
 * browser `fetch` + `ReadableStream` implementation so SSE streams are not buffered and
 * can carry an `Authorization: Bearer` header.
 */
interface SseTransport {
    /**
     * Opens the SSE request and returns the final HTTP status code once the stream closes.
     *
     * For a 2xx response [onConnected] is invoked before the first line and [onLine] receives
     * decoded lines as they arrive. Transport/network failures should throw.
     */
    suspend fun streamLines(
        url: String,
        token: String,
        clientPlatform: String,
        appVersion: String,
        acceptLanguage: String,
        onConnected: suspend () -> Unit,
        onLine: suspend (String) -> Unit,
    ): Int
}

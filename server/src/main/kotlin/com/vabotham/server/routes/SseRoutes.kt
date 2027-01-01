package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventHub
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.http.HttpRequestLifecycle
import io.ktor.server.request.httpVersion
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.utils.io.writeStringUtf8

fun Route.eventRoutes(hub: EventHub) {
    route("/events") {
        install(HttpRequestLifecycle) { cancelCallOnClose = true }
        get {
            val subscriber = hub.subscribe(call.userId)
            try {
                call.response.headers.append(HttpHeaders.CacheControl, "no-cache")
                if (call.request.httpVersion.startsWith("HTTP/1.")) {
                    call.response.headers.append(HttpHeaders.Connection, "keep-alive")
                }
                call.response.headers.append("X-Accel-Buffering", "no")
                call.respondBytesWriter(contentType = ContentType.parse("text/event-stream")) {
                    hub.stream(subscriber) { frame ->
                        writeStringUtf8(frame)
                        flush()
                    }
                }
            } catch (e: Throwable) {
                hub.unsubscribe(subscriber)
                throw e
            }
        }
    }
}

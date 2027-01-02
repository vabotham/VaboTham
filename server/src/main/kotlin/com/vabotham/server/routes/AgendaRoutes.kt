package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.service.CardService
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.agendaRoutes(service: CardService) {
    get("/agenda") {
        val payload = service.getAgenda(
            call.userId,
            call.request.queryParameters["tz_offset_minutes"],
            call.request.queryParameters["from"],
            call.request.queryParameters["to"],
        )
        call.respondText(payload, JSON_CONTENT_TYPE)
    }
}

package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.FocusService
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.focusRoutes(service: FocusService) {
    post("/cards/{cardId}/focus-sessions") {
        val cardId = call.parameters["cardId"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(
            emptyMessage = "missing focus session fields",
            invalidJsonMessage = "missing focus session fields",
        )
        call.respondService(
            service.logFocusSession(
                call.userId,
                cardId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }

    get("/focus-cards") {
        call.respondJson(
            service.listFocusCards(
                call.userId,
                call.request.queryParameters["board_id"],
                call.request.queryParameters["limit"],
                call.request.queryParameters["cursor"],
            ),
        )
    }

    get("/focus-stats") {
        val payload = service.getFocusStats(
            call.userId,
            call.request.queryParameters["board_id"],
            call.request.queryParameters["tz_offset_minutes"],
            call.request.queryParameters["from"],
            call.request.queryParameters["to"],
            call.request.queryParameters["heatmap_year"],
        )
        call.respondText(payload, JSON_CONTENT_TYPE)
    }

    get("/focus-sessions") {
        call.respondJson(
            service.listFocusSessions(
                call.userId,
                call.request.queryParameters["board_id"],
                call.request.queryParameters["limit"],
                call.request.queryParameters["cursor"],
            ),
        )
    }

    delete("/focus-sessions/{id}") {
        val sessionId = call.parameters["id"]!!
        service.deleteFocusSession(call.userId, sessionId)
        call.respondNoContent()
    }
}

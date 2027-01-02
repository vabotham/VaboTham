package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.CardService
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.cardRoutes(service: CardService) {
    get("/boards/{id}/archived") {
        val boardId = call.parameters["id"]!!
        call.respondJson(
            service.listArchivedCards(
                call.userId,
                boardId,
                call.request.queryParameters["limit"],
                call.request.queryParameters["cursor"],
            ),
        )
    }

    get("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        call.respondJson(service.getCard(call.userId, cardId))
    }

    post("/lanes/{laneId}/cards") {
        val laneId = call.parameters["laneId"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject(emptyMessage = "missing card title", invalidJsonMessage = "missing card title")
        call.respondService(
            service.createCard(
                call.userId,
                laneId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }

    patch("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject()
        call.respondJson(service.updateCard(call.userId, cardId, body))
    }

    post("/cards/{id}/move") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(
            emptyMessage = "missing or invalid target_lane_id",
            invalidJsonMessage = "missing or invalid target_lane_id",
        )
        call.respondJson(service.moveCard(call.userId, cardId, body))
    }

    delete("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        service.deleteCard(call.userId, cardId)
        call.respondNoContent()
    }

    post("/cards/{id}/restore") {
        val cardId = call.parameters["id"]!!
        call.respondJson(service.restoreCard(call.userId, cardId))
    }

    post("/cards/{id}/duplicate") {
        val sourceCardId = call.parameters["id"]!!
        if (!validUuid(sourceCardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject()
        call.respondService(
            service.duplicateCard(
                call.userId,
                sourceCardId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }
}

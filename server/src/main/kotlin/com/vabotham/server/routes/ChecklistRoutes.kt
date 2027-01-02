package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.ChecklistService
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.checklistRoutes(service: ChecklistService) {
    post("/cards/{cardId}/checklists") {
        val cardId = call.parameters["cardId"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(emptyMessage = "missing checklist text", invalidJsonMessage = "missing checklist text")
        call.respondService(
            service.createChecklistItem(
                call.userId,
                cardId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }

    patch("/checklists/{id}") {
        val itemId = call.parameters["id"]!!
        if (!validUuid(itemId)) throw ApiException.badRequest("invalid checklist item id")
        val body = call.receiveJsonObject()
        call.respondJson(service.updateChecklistItem(call.userId, itemId, body))
    }

    post("/checklists/{id}/reorder") {
        val itemId = call.parameters["id"]!!
        if (!validUuid(itemId)) throw ApiException.badRequest("invalid checklist item id")
        val body = call.receiveJsonObject()
        call.respondJson(service.reorderChecklistItem(call.userId, itemId, body))
    }

    delete("/checklists/{id}") {
        val itemId = call.parameters["id"]!!
        service.deleteChecklistItem(call.userId, itemId)
        call.respondNoContent()
    }
}

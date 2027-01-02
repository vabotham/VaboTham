package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.http.receiveOptionalJsonObject
import com.vabotham.server.service.LaneService
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.laneRoutes(service: LaneService) {
    post("/boards/{boardId}/lanes") {
        val boardId = call.parameters["boardId"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject(emptyMessage = "missing lane name", invalidJsonMessage = "missing lane name")
        call.respondService(
            service.createLane(
                call.userId,
                boardId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }

    patch("/lanes/{id}") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject()
        call.respondJson(service.updateLane(call.userId, laneId, body))
    }

    post("/lanes/{id}/reorder") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject()
        call.respondJson(service.reorderLane(call.userId, laneId, body))
    }

    delete("/lanes/{id}") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveOptionalJsonObject()
        service.deleteLane(call.userId, laneId, body)
        call.respondNoContent()
    }

    post("/lanes/{id}/restore") {
        val laneId = call.parameters["id"]!!
        call.respondJson(service.restoreLane(call.userId, laneId))
    }
}

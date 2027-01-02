package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.TagService
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.tagRoutes(service: TagService) {
    get("/boards/{boardId}/tags") {
        val boardId = call.parameters["boardId"]!!
        call.respondJson(service.listTags(call.userId, boardId))
    }

    post("/boards/{boardId}/tags") {
        val boardId = call.parameters["boardId"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject(emptyMessage = "missing tag name or color", invalidJsonMessage = "missing tag name or color")
        call.respondService(service.createTag(call.userId, boardId, body, call.request.headers["Idempotency-Key"]))
    }

    patch("/tags/{id}") {
        val tagId = call.parameters["id"]!!
        if (!validUuid(tagId)) throw ApiException.badRequest("invalid tag id")
        val body = call.receiveJsonObject()
        call.respondJson(service.updateTag(call.userId, tagId, body))
    }

    delete("/tags/{id}") {
        val tagId = call.parameters["id"]!!
        service.deleteTag(call.userId, tagId)
        call.respondNoContent()
    }
}

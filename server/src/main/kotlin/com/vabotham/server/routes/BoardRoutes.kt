package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.BoardService
import io.ktor.http.HttpHeaders
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.boardRoutes(service: BoardService) {
    get("/boards") {
        call.respondJson(
            service.listBoards(
                call.userId,
                call.request.queryParameters["limit"],
                call.request.queryParameters["cursor"],
            ),
        )
    }

    post("/boards") {
        val body = call.receiveJsonObject(emptyMessage = "missing board name", invalidJsonMessage = "missing board name")
        call.respondService(
            service.createBoard(
                call.userId,
                body,
                call.request.headers["Idempotency-Key"],
                call.request.headers[HttpHeaders.AcceptLanguage],
            ),
        )
    }

    get("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        call.respondText(service.getBoard(call.userId, boardId), JSON_CONTENT_TYPE)
    }

    get("/boards/{id}/changes") {
        val boardId = call.parameters["id"]!!
        val payload = service.getBoardChanges(
            call.userId,
            boardId,
            call.request.queryParameters["since"],
        )
        call.respondText(payload, JSON_CONTENT_TYPE)
    }

    patch("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject()
        call.respondJson(service.updateBoard(call.userId, boardId, body))
    }

    delete("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        service.deleteBoard(call.userId, boardId)
        call.respondNoContent()
    }

    post("/boards/{id}/restore") {
        val boardId = call.parameters["id"]!!
        call.respondJson(service.restoreBoard(call.userId, boardId))
    }
}

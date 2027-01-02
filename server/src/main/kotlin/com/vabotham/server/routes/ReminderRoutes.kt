package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.ReminderService
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.reminderRoutes(service: ReminderService) {
    get("/reminders") {
        call.respondJson(service.listReminders(call.userId))
    }

    get("/cards/{cardId}/reminders") {
        val cardId = call.parameters["cardId"]!!
        call.respondJson(service.listCardReminders(call.userId, cardId))
    }

    post("/cards/{cardId}/reminders") {
        val cardId = call.parameters["cardId"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(emptyMessage = "missing trigger_at", invalidJsonMessage = "missing trigger_at")
        call.respondService(
            service.createReminder(
                call.userId,
                cardId,
                body,
                call.request.headers["Idempotency-Key"],
            ),
        )
    }

    post("/reminders/{id}/snooze") {
        val reminderId = call.parameters["id"]!!
        val body = call.receiveJsonObject(emptyMessage = "missing snoozed_until", invalidJsonMessage = "missing snoozed_until")
        call.respondJson(service.snoozeReminder(call.userId, reminderId, body))
    }

    post("/reminders/{id}/fire") {
        val reminderId = call.parameters["id"]!!
        call.respondJson(service.fireReminder(call.userId, reminderId))
    }

    post("/reminders/{id}/dismiss") {
        val reminderId = call.parameters["id"]!!
        call.respondJson(service.dismissReminder(call.userId, reminderId))
    }

    delete("/reminders/{id}") {
        val reminderId = call.parameters["id"]!!
        service.deleteReminder(call.userId, reminderId)
        call.respondNoContent()
    }
}

package com.vabotham.server.routes

import com.vabotham.server.events.EventPublisher
import io.ktor.server.routing.Route

fun Route.restRoutes(db: Db, events: EventPublisher) {
    boardRoutes(db, events)
    laneRoutes(db, events)
    cardRoutes(db, events)
    checklistRoutes(db, events)
    tagRoutes(db, events)
    reminderRoutes(db, events)
    trelloImportRoutes(db, events)
    focusRoutes(db, events)
    agendaRoutes(db)
}

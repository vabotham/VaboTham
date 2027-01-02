package com.vabotham.server.routes

import com.vabotham.server.events.EventPublisher
import com.vabotham.server.service.BoardService
import com.vabotham.server.service.CardService
import com.vabotham.server.service.ChecklistService
import com.vabotham.server.service.FocusService
import com.vabotham.server.service.LaneService
import com.vabotham.server.service.ReminderService
import com.vabotham.server.service.TagService
import io.ktor.server.routing.Route

fun Route.restRoutes(db: Db, events: EventPublisher) {
    val boardService = BoardService(db, events)
    val cardService = CardService(db, events)
    boardRoutes(boardService)
    laneRoutes(LaneService(db, events))
    cardRoutes(cardService)
    checklistRoutes(ChecklistService(db, events))
    tagRoutes(TagService(db, events))
    reminderRoutes(ReminderService(db, events))
    trelloImportRoutes(db, events)
    focusRoutes(FocusService(db, events))
    agendaRoutes(cardService)
}

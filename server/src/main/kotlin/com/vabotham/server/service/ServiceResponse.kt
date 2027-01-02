package com.vabotham.server.service

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonElement

/** HTTP-level response returned by extracted domain services for REST routes. */
data class ServiceResponse(
    val status: HttpStatusCode,
    val body: JsonElement,
)

package com.vabotham.server.service

import kotlinx.serialization.json.JsonElement

/** Domain service command result; REST maps `created` to 201 vs 200. */
data class ServiceResponse(
    val created: Boolean,
    val body: JsonElement,
)

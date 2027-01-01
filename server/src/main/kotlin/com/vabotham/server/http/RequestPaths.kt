package com.vabotham.server.http

import io.ktor.http.URLDecodeException
import io.ktor.http.decodeURLPart

/**
 * Mirrors Ktor routing path matching: repeated slashes are ignored and each segment is
 * URL-decoded once. Malformed percent-encoding simply fails route matching (the router
 * will reject it as a bad request later).
 */
fun requestPathSegments(rawPath: String): List<String> {
    val clean = rawPath.substringBefore('?').substringBefore('#')
    if (clean.isEmpty() || clean == "/") return emptyList()
    return clean.split('/').filter { it.isNotEmpty() }.map { segment ->
        try {
            segment.decodeURLPart()
        } catch (_: URLDecodeException) {
            segment
        }
    }
}

fun isRequestPath(rawPath: String, vararg expectedSegments: String): Boolean {
    val segments = requestPathSegments(rawPath)
    return segments.size == expectedSegments.size &&
        segments.indices.all { segments[it] == expectedSegments[it] }
}

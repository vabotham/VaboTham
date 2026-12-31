package com.vabotham.server.routes

import com.vabotham.server.auth.userId
import com.vabotham.server.db.AccountDeleteOutcome
import com.vabotham.server.db.AccountDeletionService
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.http.apiErrorEnvelopeJson
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Authenticated hard-delete endpoint (GDPR Art. 17 / Google Play account deletion).
 * Uses a Clerk-first durable saga + outbox (`pending_account_deletions`): records intent, deletes
 * the external Clerk user first (with bounded retries) so a Clerk outage preserves app data and
 * session, then commits `clerk_deleted = TRUE` (blocking cached JWTs across nodes), closes open
 * SSE streams, and transactionally erases all 9 Postgres tables with background outbox fallback.
 */
fun Route.accountRoutes(deletionService: AccountDeletionService) {
    delete("/me") {
        val uid = call.userId
        when (val outcome = deletionService.deleteAccount(uid)) {
            AccountDeleteOutcome.Unconfigured -> {
                call.respondText(
                    apiErrorEnvelopeJson(
                        code = "clerk_delete_unavailable",
                        message = "Account deletion is unavailable because auth cleanup is not configured.",
                    ),
                    JSON_CONTENT_TYPE,
                    HttpStatusCode.ServiceUnavailable,
                )
            }
            is AccountDeleteOutcome.ClerkFailed -> {
                call.respondText(
                    apiErrorEnvelopeJson(
                        code = "account_delete_failed",
                        message = "We could not delete your account right now. Nothing was deleted — please try again.",
                        extra = mapOf(
                            "data_deleted" to JsonPrimitive(false),
                            "clerk_deleted" to JsonPrimitive(false),
                        ),
                    ),
                    JSON_CONTENT_TYPE,
                    HttpStatusCode.BadGateway,
                )
            }
            is AccountDeleteOutcome.Deleted -> {
                val body = buildJsonObject {
                    put("deleted", true)
                    put("clerk_deleted", true)
                    put(
                        "deleted_counts",
                        buildJsonObject {
                            outcome.counts.forEach { (k, v) -> put(k, v) }
                        },
                    )
                }
                call.respondText(body.toString(), JSON_CONTENT_TYPE, HttpStatusCode.OK)
            }
            AccountDeleteOutcome.DbWipePending -> {
                val body = buildJsonObject {
                    put("deleted", true)
                    put("clerk_deleted", true)
                    put("db_wipe_pending", true)
                }
                call.respondText(body.toString(), JSON_CONTENT_TYPE, HttpStatusCode.Accepted)
            }
        }
    }
}

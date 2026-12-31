package com.vabotham.server.valkey

import com.vabotham.server.observability.AlertDedupeStore
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Shared Valkey fingerprint dedupe store (`SET NX PX`) across replicas.
 * Falls back to returning `true` (permitting the per-node deduped alert) on Valkey error so alert
 * delivery is never silently suppressed during a cache outage.
 */
class ValkeyAlertDedupeStore(
    private val store: ValkeyStore,
) : AlertDedupeStore {
    override fun tryAcquire(fingerprint: String, ttlMillis: Long): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(fingerprint.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return try {
            store.setIfAbsent("alert:dedupe:$hex", "1", ttlMillis)
        } catch (_: Throwable) {
            true
        }
    }
}

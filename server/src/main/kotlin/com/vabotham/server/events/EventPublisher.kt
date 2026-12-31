package com.vabotham.server.events

/** Post-commit invalidation publisher implemented by the SSE EventHub or Valkey event bus. */
interface EventPublisher {
    suspend fun publishEvent(userId: String, event: InvalidationEvent)
}

/** Control-plane hook for tearing down a user's active SSE streams across nodes (e.g. account deletion). */
interface UserStreamCloser {
    suspend fun closeUser(userId: String)
}

object NoOpEventPublisher : EventPublisher, UserStreamCloser {
    override suspend fun publishEvent(userId: String, event: InvalidationEvent) = Unit
    override suspend fun closeUser(userId: String) = Unit
}

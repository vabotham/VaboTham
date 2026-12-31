package com.vabotham.shared.state

/** Small JVM-backed lock used to serialize access to controller-owned mutable state. */
internal expect class StateLock() {
    fun <T> withLock(block: () -> T): T
}

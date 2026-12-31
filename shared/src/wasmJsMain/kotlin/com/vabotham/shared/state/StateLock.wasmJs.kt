package com.vabotham.shared.state

internal actual class StateLock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = block()
}

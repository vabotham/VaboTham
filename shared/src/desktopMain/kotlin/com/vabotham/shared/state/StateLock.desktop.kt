package com.vabotham.shared.state

import java.util.concurrent.locks.ReentrantLock

internal actual class StateLock actual constructor() {
    private val lock = ReentrantLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

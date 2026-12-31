package com.vabotham.core

import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

private val secureRandom = SecureRandom()
private val lastUuidState = AtomicLong(0)

actual fun platformNowMillis(): Long = System.currentTimeMillis()

actual fun platformSecureRandomBytes(size: Int): ByteArray =
    ByteArray(size).also(secureRandom::nextBytes)

actual fun platformUuidV7State(nowMs: Long): UuidV7State {
    while (true) {
        val prev = lastUuidState.get()
        val prevMs = prev ushr 12
        var nextMs = nowMs
        var seq: Int
        if (nowMs > prevMs) {
            seq = 0
        } else {
            nextMs = prevMs
            seq = ((prev and 0x0FFFL).toInt() + 1) and 0x0FFF
            if (seq == 0) nextMs += 1
        }
        val desired = (nextMs shl 12) or seq.toLong()
        if (lastUuidState.compareAndSet(prev, desired)) {
            return UuidV7State(nextMs, seq)
        }
    }
}

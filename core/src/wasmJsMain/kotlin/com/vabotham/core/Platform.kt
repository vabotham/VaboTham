@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.core

private fun jsNowMillis(): Double = js("Date.now()")

private fun jsRandomHex(size: Int): String = js(
    """(function () {
        if (!globalThis.crypto || typeof globalThis.crypto.getRandomValues !== 'function') {
            throw new Error('Secure random source (crypto.getRandomValues) is unavailable');
        }
        var bytes = new Uint8Array(size);
        globalThis.crypto.getRandomValues(bytes);
        var out = '';
        for (var j = 0; j < bytes.length; j++) out += ('0' + bytes[j].toString(16)).slice(-2);
        return out;
    })()"""
)

private var lastUuidState = 0L

actual fun platformNowMillis(): Long = jsNowMillis().toLong()

actual fun platformSecureRandomBytes(size: Int): ByteArray {
    if (size <= 0) return ByteArray(0)
    val hex = jsRandomHex(size)
    val out = ByteArray(size)
    for (i in 0 until size) {
        val hi = hex[i * 2]
        val lo = hex[i * 2 + 1]
        out[i] = ((hexDigit(hi) shl 4) or hexDigit(lo)).toByte()
    }
    return out
}

private fun hexDigit(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> 0
}

actual fun platformUuidV7State(nowMs: Long): UuidV7State {
    val prev = lastUuidState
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
    lastUuidState = (nextMs shl 12) or seq.toLong()
    return UuidV7State(nextMs, seq)
}

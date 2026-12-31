package com.vabotham.core

data class UuidV7State(val ms: Long, val seq: Int)

expect fun platformNowMillis(): Long

expect fun platformSecureRandomBytes(size: Int): ByteArray

expect fun platformUuidV7State(nowMs: Long): UuidV7State

/** RFC 9562 time-ordered UUIDv7 generator. */
object UuidV7 {
    private const val HEX = "0123456789abcdef"

    fun generate(nowMs: Long = platformNowMillis()): String {
        val state = platformUuidV7State(nowMs)
        val randomTail = platformSecureRandomBytes(8)
        val bytes = ByteArray(16)
        bytes[0] = ((state.ms ushr 40) and 0xFF).toByte()
        bytes[1] = ((state.ms ushr 32) and 0xFF).toByte()
        bytes[2] = ((state.ms ushr 24) and 0xFF).toByte()
        bytes[3] = ((state.ms ushr 16) and 0xFF).toByte()
        bytes[4] = ((state.ms ushr 8) and 0xFF).toByte()
        bytes[5] = (state.ms and 0xFF).toByte()
        bytes[6] = (0x70 or ((state.seq ushr 8) and 0x0F)).toByte()
        bytes[7] = (state.seq and 0xFF).toByte()
        bytes[8] = (((randomTail[0].toInt() and 0x3F) or 0x80)).toByte()
        for (i in 9..15) bytes[i] = randomTail[i - 8]
        return format(bytes)
    }

    fun format(bytes: ByteArray): String {
        val out = CharArray(36)
        var pos = 0
        for (i in bytes.indices) {
            if (i == 4 || i == 6 || i == 8 || i == 10) out[pos++] = '-'
            val v = bytes[i].toInt() and 0xFF
            out[pos++] = HEX[v ushr 4]
            out[pos++] = HEX[v and 0x0F]
        }
        return out.concatToString()
    }

    fun isValid(text: String): Boolean {
        if (text.length != 36) return false
        for (i in text.indices) {
            val c = text[i]
            if (i == 8 || i == 13 || i == 18 || i == 23) {
                if (c != '-') return false
            } else {
                val ok = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
                if (!ok) return false
            }
        }
        return true
    }
}

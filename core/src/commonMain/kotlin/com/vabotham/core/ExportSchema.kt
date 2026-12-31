package com.vabotham.core

/** Stable customer-export contract shared by server responses and client file naming. */
object ExportSchema {
    const val FORMAT = "vabotham.export"
    const val VERSION = 1
    const val MIME_TYPE = "application/json"

    fun fileName(nowEpochSecs: Long = UtcTime.nowEpochSeconds()): String {
        val date = UtcTime.formatUtcIsoEpoch(nowEpochSecs).substring(0, 10)
        return "vabotham-export-$date.json"
    }
}

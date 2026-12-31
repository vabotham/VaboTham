package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ExportSchemaTest {
    @Test
    fun fileNameUsesUtcDate() {
        assertEquals("vabotham-export-2026-12-28.json", ExportSchema.fileName(UtcTime.parseUtcIsoEpochSecs("2026-12-28T23:59:59Z")))
        assertEquals("vabotham-export-2026-12-29.json", ExportSchema.fileName(UtcTime.parseUtcIsoEpochSecs("2026-12-29T00:00:00Z")))
    }
}

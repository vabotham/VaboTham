package com.vabotham.desktop

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WindowIconTest {
    @Test
    fun loadsSquareTransparentWindowIconsAcrossExpectedSizes() {
        val icons = WindowIcon.loadImages()

        assertEquals(listOf(16, 24, 32, 48, 64, 128, 256, 512), icons.map { it.width })
        assertTrue(icons.all { it.height == it.width })
        assertTrue(icons.all { it.type == BufferedImage.TYPE_INT_ARGB })
        val largest = icons.last()
        assertEquals(0, largest.getRGB(0, 0).ushr(24))
        assertTrue(largest.getRGB(256, 256).ushr(24) > 0)
    }
}

package com.vabotham.desktop

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** Loads multi-size VaboTham raster icons for the runtime AWT window (`_NET_WM_ICON`). */
internal object WindowIcon {
    private val sizes = listOf(16, 24, 32, 48, 64, 128, 256, 512)

    fun loadImages(): List<BufferedImage> = try {
        val source = javaClass.getResourceAsStream("/vabotham.png")
            ?.use { ImageIO.read(it) }
            ?: return emptyList()
        sizes.map { size ->
            BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also { target ->
                val graphics = target.createGraphics()
                try {
                    graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC,
                    )
                    graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    graphics.drawImage(source, 0, 0, size, size, null)
                } finally {
                    graphics.dispose()
                }
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

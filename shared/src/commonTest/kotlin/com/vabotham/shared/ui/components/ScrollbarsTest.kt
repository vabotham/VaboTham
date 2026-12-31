package com.vabotham.shared.ui.components

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeScrollableState(
    override val canScrollForward: Boolean,
    override val canScrollBackward: Boolean,
) : ScrollableState {
    val dispatchedDeltas = mutableListOf<Float>()

    override val isScrollInProgress: Boolean = false

    override suspend fun scroll(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) = Unit

    override fun dispatchRawDelta(delta: Float): Float {
        dispatchedDeltas += delta
        return delta
    }
}

class ScrollbarsTest {
    @Test
    fun computeScrollbarGeometryScalesAndClampsThumb() {
        assertNull(computeScrollbarGeometry(4f, 0.5f, 0f, barThicknessPx = 4f, edgeInsetPx = 2f, minThumbPx = 24f))

        val mid = computeScrollbarGeometry(
            viewportLength = 204f,
            visibleRatio = 0.5f,
            scrollFraction = 0.5f,
            barThicknessPx = 4f,
            edgeInsetPx = 2f,
            minThumbPx = 24f,
        )
        assertNotNull(mid)
        assertEquals(2f, mid.trackStart)
        assertEquals(200f, mid.trackLength)
        assertEquals(100f, mid.thumbLength)
        assertEquals(52f, mid.thumbStart)

        val tiny = computeScrollbarGeometry(
            viewportLength = 104f,
            visibleRatio = 0.01f,
            scrollFraction = 1f,
            barThicknessPx = 4f,
            edgeInsetPx = 2f,
            minThumbPx = 24f,
        )
        assertNotNull(tiny)
        assertEquals(24f, tiny.thumbLength)
        assertEquals(78f, tiny.thumbStart)
    }

    @Test
    fun thumbGrabOffsetAndFractionalGrabScaleAcrossThumbResizes() {
        val geom = ScrollbarTrackGeometry(trackStart = 2f, trackLength = 200f, thumbStart = 52f, thumbLength = 50f)
        // Grab inside thumb keeps relative offset (zero jump)
        assertEquals(15f, computeScrollbarThumbGrabOffset(67f, geom))
        assertEquals(0.3f, computeScrollbarThumbGrabFraction(67f, geom), 0.001f)
        assertEquals(
            0.33333334f,
            scrollbarFractionForPointer(pointerAlongAxis = 67f, grabOffsetInThumb = 15f, geometry = geom),
            0.001f,
        )
        // Shrinking thumb keeps grabbed relative point aligned at end of track
        val shrunkGeom = ScrollbarTrackGeometry(trackStart = 2f, trackLength = 200f, thumbStart = 172f, thumbLength = 30f)
        assertEquals(0.3f * 30f, 0.3f * shrunkGeom.thumbLength, 0.001f)
        assertEquals(
            1.0f,
            scrollbarFractionForPointerWithGrabFraction(
                pointerAlongAxis = 181f,
                grabFractionInThumb = 0.3f,
                geometry = shrunkGeom,
            ),
            0.001f,
        )
        // Dragging further right advances fraction proportionally
        assertEquals(
            1.0f,
            scrollbarFractionForPointer(pointerAlongAxis = 300f, grabOffsetInThumb = 15f, geometry = geom),
        )
        assertEquals(
            0.0f,
            scrollbarFractionForPointer(pointerAlongAxis = -20f, grabOffsetInThumb = 15f, geometry = geom),
        )

        // Click on track outside thumb centers thumb around pointer
        val trackGrab = computeScrollbarThumbGrabOffset(177f, geom)
        assertEquals(25f, trackGrab)
        assertEquals(0.5f, computeScrollbarThumbGrabFraction(177f, geom), 0.001f)
        assertEquals(1.0f, scrollbarFractionForPointerWithGrabFraction(177f, 0.5f, geom))
    }

    @Test
    fun estimateLazyScrollbarVisualAccountsForSpacingPaddingAndBounds() {
        assertNull(
            estimateLazyScrollbarVisual(
                itemCount = 10,
                visibleAvgSize = 40f,
                mainAxisItemSpacing = 8,
                beforeContentPadding = 12,
                afterContentPadding = 16,
                firstVisibleIndex = 0,
                firstVisibleScrollOffset = 0,
                viewportLength = 200f,
                canScrollForward = false,
                canScrollBackward = false,
            ),
        )

        // Total = 12 + 16 + 10*40 + 9*8 = 500; maxScroll = 300
        val top = estimateLazyScrollbarVisual(
            itemCount = 10,
            visibleAvgSize = 40f,
            mainAxisItemSpacing = 8,
            beforeContentPadding = 12,
            afterContentPadding = 16,
            firstVisibleIndex = 0,
            firstVisibleScrollOffset = 0,
            viewportLength = 200f,
            canScrollForward = true,
            canScrollBackward = false,
        )
        assertNotNull(top)
        assertEquals(0.4f, top.visibleRatio, 0.001f)
        assertEquals(0f, top.scrollFraction, 0.001f)
        assertEquals(300f, top.maxScrollPx, 0.001f)

        // Near bottom where tall previous items caused rawScrolledPx > estTotal - viewport:
        // maxScrollPx clamps cleanly so scrolledPx <= maxScrollPx and fraction <= 1f.
        val nearBottom = estimateLazyScrollbarVisual(
            itemCount = 10,
            visibleAvgSize = 20f,
            mainAxisItemSpacing = 8,
            beforeContentPadding = 12,
            afterContentPadding = 16,
            firstVisibleIndex = 9,
            firstVisibleScrollOffset = 10,
            viewportLength = 200f,
            canScrollForward = true,
            canScrollBackward = true,
        )
        assertNotNull(nearBottom)
        assertTrue(nearBottom.maxScrollPx >= nearBottom.currentScrolledPx)
        assertEquals(1f, nearBottom.scrollFraction, 0.001f)

        // At true bottom (!canScrollForward), scrollFraction pins to 1f
        val end = estimateLazyScrollbarVisual(
            itemCount = 10,
            visibleAvgSize = 40f,
            mainAxisItemSpacing = 8,
            beforeContentPadding = 12,
            afterContentPadding = 16,
            firstVisibleIndex = 6,
            firstVisibleScrollOffset = 0,
            viewportLength = 200f,
            canScrollForward = false,
            canScrollBackward = true,
        )
        assertNotNull(end)
        assertEquals(1f, end.scrollFraction, 0.001f)
        assertEquals(end.maxScrollPx, end.currentScrolledPx, 0.001f)
    }

    @Test
    fun scrollLazyStateToFractionGuardsEndpointsWithoutReversing() {
        val nearEndVisual = ScrollbarVisualState(
            visibleRatio = 0.4f,
            scrollFraction = 1f,
            maxScrollPx = 280f,
            currentScrolledPx = 280f,
        )
        val canForward = FakeScrollableState(canScrollForward = true, canScrollBackward = true)
        scrollLazyStateToFraction(canForward, fraction = 1f, visual = nearEndVisual)
        assertEquals(listOf(1f), canForward.dispatchedDeltas)

        val cannotForward = FakeScrollableState(canScrollForward = false, canScrollBackward = true)
        scrollLazyStateToFraction(cannotForward, fraction = 1f, visual = nearEndVisual)
        assertTrue(cannotForward.dispatchedDeltas.isEmpty())

        val nearStartVisual = ScrollbarVisualState(
            visibleRatio = 0.4f,
            scrollFraction = 0f,
            maxScrollPx = 280f,
            currentScrolledPx = 0f,
        )
        val canBackward = FakeScrollableState(canScrollForward = true, canScrollBackward = true)
        scrollLazyStateToFraction(canBackward, fraction = 0f, visual = nearStartVisual)
        assertEquals(listOf(-1f), canBackward.dispatchedDeltas)

        val cannotBackward = FakeScrollableState(canScrollForward = true, canScrollBackward = false)
        scrollLazyStateToFraction(cannotBackward, fraction = 0f, visual = nearStartVisual)
        assertTrue(cannotBackward.dispatchedDeltas.isEmpty())
    }

    @Test
    fun hitStripDetectionMatchesReservedBottomOrRightGutter() {
        assertTrue(isPointInScrollbarStrip(crossCoord = 35f, crossViewportSize = 40f, hitStripPx = 10f))
        assertTrue(isPointInScrollbarStrip(crossCoord = 30f, crossViewportSize = 40f, hitStripPx = 10f))
        assertFalse(isPointInScrollbarStrip(crossCoord = 28f, crossViewportSize = 40f, hitStripPx = 10f))
        assertFalse(isPointInScrollbarStrip(crossCoord = 41f, crossViewportSize = 40f, hitStripPx = 10f))
        assertFalse(isPointInScrollbarStrip(crossCoord = 0f, crossViewportSize = 0f, hitStripPx = 10f))
    }
}

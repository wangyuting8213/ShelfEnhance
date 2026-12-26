package com.shelfenhance.coloros.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetHeightMathTest {

    @Test
    fun `clampHeightDp enforces 80 to 640 bounds`() {
        assertEquals(80, WidgetHeightMath.clampHeightDp(-10))
        assertEquals(80, WidgetHeightMath.clampHeightDp(0))
        assertEquals(80, WidgetHeightMath.clampHeightDp(79))
        assertEquals(80, WidgetHeightMath.clampHeightDp(80))
        assertEquals(260, WidgetHeightMath.clampHeightDp(260))
        assertEquals(640, WidgetHeightMath.clampHeightDp(640))
        assertEquals(640, WidgetHeightMath.clampHeightDp(641))
        assertEquals(640, WidgetHeightMath.clampHeightDp(2000))
    }

    @Test
    fun `dpToPx and pxToDp reflect dynamic density changes`() {
        assertEquals(360, WidgetHeightMath.dpToPx(180, 2.0f))
        assertEquals(495, WidgetHeightMath.dpToPx(180, 2.75f))
        assertEquals(630, WidgetHeightMath.dpToPx(180, 3.5f))

        assertEquals(180, WidgetHeightMath.pxToDp(360, 2.0f))
        assertEquals(180, WidgetHeightMath.pxToDp(495, 2.75f))
        assertEquals(180, WidgetHeightMath.pxToDp(630, 3.5f))
    }

    @Test
    fun `dpToPx and pxToDp safely handle non-positive inputs and densities`() {
        assertEquals(1, WidgetHeightMath.dpToPx(0, 3.0f))
        assertEquals(1, WidgetHeightMath.dpToPx(-50, 3.0f))
        assertEquals(180, WidgetHeightMath.dpToPx(180, 0f))
        assertEquals(180, WidgetHeightMath.dpToPx(180, -2.5f))

        assertEquals(0, WidgetHeightMath.pxToDp(0, 3.0f))
        assertEquals(0, WidgetHeightMath.pxToDp(-100, 3.0f))
        assertEquals(180, WidgetHeightMath.pxToDp(180, 0f))
        assertEquals(180, WidgetHeightMath.pxToDp(180, -2.0f))
        assertEquals(1, WidgetHeightMath.pxToDp(1, 3.5f))
    }
}

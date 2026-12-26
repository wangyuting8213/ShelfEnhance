package com.shelfenhance.coloros.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSpecMapperTest {

    @Test
    fun `stableTypeId is deterministic and stays in synthetic range`() {
        val usedA = mutableSetOf<Int>()
        val usedB = mutableSetOf<Int>()
        val id1 = WidgetSpecMapper.stableTypeId("com.example.app", "com.example.Widget", 2, usedA)
        val id2 = WidgetSpecMapper.stableTypeId("com.example.app", "com.example.Widget", 2, usedB)
        assertEquals(id1, id2)
        assertTrue(WidgetSpecMapper.isSyntheticType(id1))
        assertFalse(WidgetSpecMapper.isSyntheticType(12345))
        assertFalse(WidgetSpecMapper.isSyntheticType(WidgetSpecMapper.SYNTHETIC_TYPE_BASE - 1))
        assertFalse(
            WidgetSpecMapper.isSyntheticType(
                WidgetSpecMapper.SYNTHETIC_TYPE_BASE + WidgetSpecMapper.SYNTHETIC_TYPE_SPAN
            )
        )
    }

    @Test
    fun `stableTypeId resolves collisions via linear probing`() {
        val used = mutableSetOf<Int>()
        val first = WidgetSpecMapper.stableTypeId("com.example.app", "com.example.Widget", 1, used)
        val second = WidgetSpecMapper.stableTypeId("com.example.app", "com.example.Widget", 1, used)
        assertNotEquals(first, second)
        assertTrue(WidgetSpecMapper.isSyntheticType(second))
        assertEquals(first + 1, second)
    }

    @Test
    fun `stableGroupId is deterministic and stays in synthetic group range`() {
        val g1 = WidgetSpecMapper.stableGroupId("com.example.clock")
        val g2 = WidgetSpecMapper.stableGroupId("com.example.clock")
        val g3 = WidgetSpecMapper.stableGroupId("com.example.weather")
        assertEquals(g1, g2)
        assertNotEquals(g1, g3)
        assertTrue(WidgetSpecMapper.isSyntheticGroup(g1))
        assertTrue(WidgetSpecMapper.isSyntheticGroup(g3))
    }

    @Test
    fun `computeCellCount follows Android AppWidget formula`() {
        assertEquals(1, WidgetSpecMapper.computeCellCount(0))
        assertEquals(1, WidgetSpecMapper.computeCellCount(40))
        assertEquals(2, WidgetSpecMapper.computeCellCount(110))
        assertEquals(3, WidgetSpecMapper.computeCellCount(180))
        assertEquals(4, WidgetSpecMapper.computeCellCount(250))
    }

    @Test
    fun `mapDefaultSize only returns supported ColorOS grid sizes`() {
        assertEquals(
            WidgetSpecMapper.SIZE_2X2,
            WidgetSpecMapper.mapDefaultSize(WidgetSpecMapper.WidgetMetrics(110, 110))
        )
        assertEquals(
            WidgetSpecMapper.SIZE_4X2,
            WidgetSpecMapper.mapDefaultSize(WidgetSpecMapper.WidgetMetrics(250, 110))
        )
        assertEquals(
            WidgetSpecMapper.SIZE_4X4,
            WidgetSpecMapper.mapDefaultSize(WidgetSpecMapper.WidgetMetrics(250, 250))
        )
        assertEquals(
            WidgetSpecMapper.SIZE_4X4,
            WidgetSpecMapper.mapDefaultSize(
                WidgetSpecMapper.WidgetMetrics(
                    minWidthDp = 110,
                    minHeightDp = 110,
                    targetCellWidth = 4,
                    targetCellHeight = 3
                )
            )
        )
    }

    @Test
    fun `computeSizesForWidget respects multiSize and never emits size 4 or 5`() {
        val fullyResizable = WidgetSpecMapper.WidgetMetrics(
            minWidthDp = 110,
            minHeightDp = 110,
            minResizeWidthDp = 110,
            minResizeHeightDp = 110,
            resizeMode = WidgetSpecMapper.RESIZE_HORIZONTAL or WidgetSpecMapper.RESIZE_VERTICAL
        )
        val multi = WidgetSpecMapper.computeSizesForWidget(fullyResizable, multiSize = true)
        assertEquals(listOf(1, 2, 3), multi)
        assertTrue(multi.all { WidgetSpecMapper.isSupportedSize(it) })

        val single = WidgetSpecMapper.computeSizesForWidget(fullyResizable, multiSize = false)
        assertEquals(listOf(1), single)

        val verticalOnly = WidgetSpecMapper.WidgetMetrics(
            minWidthDp = 250,
            minHeightDp = 110,
            minResizeHeightDp = 110,
            resizeMode = WidgetSpecMapper.RESIZE_VERTICAL
        )
        assertEquals(
            listOf(2, 3),
            WidgetSpecMapper.computeSizesForWidget(verticalOnly, multiSize = true)
        )

        val fixed = WidgetSpecMapper.WidgetMetrics(
            minWidthDp = 250,
            minHeightDp = 110,
            resizeMode = WidgetSpecMapper.RESIZE_NONE
        )
        assertEquals(
            listOf(2),
            WidgetSpecMapper.computeSizesForWidget(fixed, multiSize = true)
        )
    }

    @Test
    fun `formatWidgetName handles suffix toggle and blank label`() {
        assertEquals("天气 (4×2)", WidgetSpecMapper.formatWidgetName("天气", 2, true))
        assertEquals("天气", WidgetSpecMapper.formatWidgetName("天气", 2, false))
        assertEquals("小部件 (2×2)", WidgetSpecMapper.formatWidgetName("  ", 1, true))
    }

    @Test
    fun `parseAndroidResourceUrl parses numeric and named resource URIs`() {
        assertEquals(
            WidgetSpecMapper.AndroidResourceRef("com.github.android", 2131623936),
            WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.github.android/2131623936")
        )
        assertEquals(
            WidgetSpecMapper.AndroidResourceRef("com.example.app", 0),
            WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/0")
        )
        assertEquals(
            WidgetSpecMapper.AndroidResourceRef("com.example.app", null, "mipmap", "ic_launcher"),
            WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/mipmap/ic_launcher")
        )
    }

    @Test
    fun `parseAndroidResourceUrl strips query fragment and extra slashes`() {
        assertEquals(
            WidgetSpecMapper.AndroidResourceRef("com.example.app", 42),
            WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app//42/?v=1#frag")
        )
        assertEquals(
            WidgetSpecMapper.AndroidResourceRef("com.example.app", null, "drawable", "ic_widget"),
            WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/drawable/ic_widget?night=1")
        )
    }

    @Test
    fun `parseAndroidResourceUrl rejects invalid or non-resource URIs`() {
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl(""))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("https://example.com/icon.png"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource:///123"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/-5"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/abc"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/a/b/c"))
        assertNull(WidgetSpecMapper.parseAndroidResourceUrl("android.resource://com.example.app/mipmap//ic_launcher"))
    }

    @Test
    fun `computeFingerprint detects groupIcon desc and resizable changes`() {
        val base = WidgetSpecMapper.WidgetFingerprintEntry(
            type = 810_000_001,
            groupId = 81_000_001,
            groupIcon = "@100",
            name = "时钟 (4×2)",
            desc = "@200",
            preview = "@300",
            size = WidgetSpecMapper.SIZE_4X2,
            packageName = "com.example.clock",
            componentName = "com.example.clock.Widget",
            minWidth = 250,
            minHeight = 110,
            resizable = true,
            cardCfgType = 101
        )
        val baseFp = WidgetSpecMapper.computeFingerprint(listOf(base))
        assertEquals(baseFp, WidgetSpecMapper.computeFingerprint(listOf(base.copy())))
        assertNotEquals(baseFp, WidgetSpecMapper.computeFingerprint(listOf(base.copy(groupIcon = "@101"))))
        assertNotEquals(baseFp, WidgetSpecMapper.computeFingerprint(listOf(base.copy(desc = "@201"))))
        assertNotEquals(baseFp, WidgetSpecMapper.computeFingerprint(listOf(base.copy(resizable = false))))
    }
}

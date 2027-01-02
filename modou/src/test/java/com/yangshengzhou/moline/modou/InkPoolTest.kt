package com.yangshengzhou.moline.modou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkPoolTest {

    private fun tile(key: Long, segments: Int): InkTile = InkTile(
        key = key,
        originX = 0.0,
        originY = 0.0,
        lines = arrayOf(
            LineChunk(
                styleId = 0,
                style = Style(argb = 0xFF000000.toInt()),
                segments = FloatArray(segments * 4),
                segmentCount = segments,
            ),
        ),
        fills = InkTile.EMPTY_FILLS,
    )

    @Test
    fun hitAndMissCounted() {
        val pool = InkPool(maxBytes = 1 shl 20)
        assertNull(pool.get(1L))
        pool.put(tile(1L, 4))
        assertNotNull(pool.get(1L))
        assertEquals(1L, pool.hits)
        assertEquals(1L, pool.misses)
    }

    @Test
    fun budgetEvictsLeastRecentlyUsed() {
        // 每块约 10*16+64+64 = 288 字节，预算只够两块
        val pool = InkPool(maxBytes = 600L)
        pool.put(tile(1L, 10))
        pool.put(tile(2L, 10))
        pool.get(1L) // 1 变最近使用
        pool.put(tile(3L, 10))
        assertTrue(pool.bytes <= 600L)
        assertNotNull(pool.get(1L))
        assertNull(pool.get(2L))
    }

    @Test
    fun reinsertSameKeyDoesNotDoubleCountBytes() {
        val pool = InkPool(maxBytes = 1 shl 20)
        pool.put(tile(7L, 10))
        val once = pool.bytes
        pool.put(tile(7L, 10))
        assertEquals(once, pool.bytes)
        assertEquals(1, pool.size)
    }
}

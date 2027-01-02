package com.yangshengzhou.moline.modou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridTest {

    @Test
    fun queryReturnsEntitiesCoveredByCells() {
        val grid = SpatialGrid(0.0, 0.0, 100.0, 100.0, 10, 10)
        // 0 号实体在 (5,5)，1 号实体横跨整幅，2 号实体在 (95,95)
        val boxes = arrayOf(
            doubleArrayOf(4.0, 4.0, 6.0, 6.0),
            doubleArrayOf(0.0, 0.0, 100.0, 100.0),
            doubleArrayOf(94.0, 94.0, 96.0, 96.0),
            null,
        )
        grid.build(boxes.size) { boxes[it] }

        val out = IntBag(16)
        grid.query(0.0, 0.0, 10.0, 10.0, out)
        val hit = out.toArray().toSet()
        assertTrue(0 in hit)
        assertTrue(1 in hit)
        assertFalse(2 in hit)

        grid.query(90.0, 90.0, 100.0, 100.0, out)
        val hit2 = out.toArray().toSet()
        assertTrue(2 in hit2)
        assertTrue(1 in hit2)
        assertFalse(0 in hit2)
    }

    @Test
    fun repeatedQueryDoesNotDuplicate() {
        val grid = SpatialGrid(0.0, 0.0, 100.0, 100.0, 4, 4)
        val boxes = arrayOf(doubleArrayOf(0.0, 0.0, 100.0, 100.0))
        grid.build(1) { boxes[it] }
        val out = IntBag(4)
        grid.query(0.0, 0.0, 100.0, 100.0, out)
        assertEquals(1, out.size)
    }

    @Test
    fun cellBoundsCoverFullExtent() {
        val grid = SpatialGrid(-10.0, -20.0, 30.0, 20.0, 4, 4)
        val out = DoubleArray(4)
        grid.cellBounds(0, out)
        assertEquals(-10.0, out[0], 1e-12)
        assertEquals(-20.0, out[1], 1e-12)
        grid.cellBounds(15, out)
        assertEquals(30.0, out[2], 1e-12)
        assertEquals(20.0, out[3], 1e-12)
    }
}

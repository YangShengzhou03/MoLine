package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RTreeTest {
    @Test
    fun query_onlyReturnsIntersecting() {
        val boxes = listOf(
            BoundingBox(0f, 0f, 1f, 1f),
            BoundingBox(10f, 10f, 11f, 11f),
            BoundingBox(20f, 20f, 21f, 21f),
        )
        val tree = RTree.build(boundsProvider = { boxes[it] }, count = boxes.size)
        val out = ArrayList<Int>()
        tree.queryVisible(BoundingBox(0.5f, 0.5f, 10.5f, 10.5f), out)
        assertEquals(2, out.size)
        assertTrue(out.contains(0))
        assertTrue(out.contains(1))
    }

    @Test
    fun emptyQuery_returnsNothing() {
        val boxes = listOf(BoundingBox(0f, 0f, 1f, 1f))
        val tree = RTree.build(boundsProvider = { boxes[it] }, count = boxes.size)
        val out = ArrayList<Int>()
        tree.queryVisible(BoundingBox(100f, 100f, 200f, 200f), out)
        assertTrue(out.isEmpty())
    }
}

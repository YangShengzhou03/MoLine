package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSplitterTest {

    private fun geom(
        vertices: FloatArray,
        types: IntArray,
        counts: IntArray,
        texts: List<TextEntity> = emptyList(),
    ): GeometryModel {
        val offsets = IntArray(types.size)
        var acc = 0
        for (i in types.indices) {
            offsets[i] = acc
            acc += counts[i] * 2
        }
        return GeometryModel(
            vertices = vertices,
            entityTypes = types,
            entityOffsets = offsets,
            entityCounts = counts,
            layerIds = IntArray(types.size) { 0 },
            colorIndices = IntArray(types.size) { 7 },
            lineWidths = FloatArray(types.size) { 0f },
            textEntities = texts,
        )
    }

    /** A3 图框矩形（闭合多段线，5 点）。 */
    private fun a3Rect(): Pair<FloatArray, IntArray> {
        val v = floatArrayOf(
            0f, 0f, 420f, 0f, 420f, 297f, 0f, 297f, 0f, 0f,
        )
        return v to intArrayOf(5)
    }

    private fun modelOf(g: GeometryModel, blocks: Map<String, BlockDefinition>, inserts: List<InsertRecord>) =
        DrawingModel(
            geometry = g,
            layers = listOf(Layer(0, "0", 7)),
            blocks = blocks,
            inserts = inserts,
            bounds = BoundingBox(0f, 0f, 500f, 297f),
            skippedCount = 0,
            stats = ParseStats("test", 0, g.entityCount, 0),
        )

    @Test
    fun split_twoBlockFrames_createsOrderedPages() {
        val (rv, rc) = a3Rect()
        val blockGeom = geom(rv, intArrayOf(EntityType.LWPOLYLINE.code), rc)
        val modelGeom = geom(
            floatArrayOf(
                0f, 0f, 0f, 0f,     // INSERT 占位（图框 1）
                10f, 10f, 20f, 10f,  // 图框 1 内一条线
                500f, 0f, 500f, 0f,  // INSERT 占位（图框 2）
                510f, 10f, 520f, 10f,// 图框 2 内一条线
            ),
            intArrayOf(EntityType.INSERT.code, EntityType.LINE.code, EntityType.INSERT.code, EntityType.LINE.code),
            intArrayOf(2, 2, 2, 2),
        )
        val model = modelOf(
            modelGeom,
            mapOf("图框A3" to BlockDefinition("图框A3", 0f, 0f, blockGeom)),
            listOf(
                InsertRecord(0, "图框A3", 0f, 0f, 1f, 1f, 0f),
                InsertRecord(2, "图框A3", 500f, 0f, 1f, 1f, 0f),
            ),
        )
        val pages = FrameSplitter.split(model)
        assertEquals(2, pages.size)
        assertEquals("图纸 1", pages[0].name)
        assertEquals("图纸 2", pages[1].name)
        assertEquals(0f, pages[0].bounds.minX, 0.001f)
        assertEquals(500f, pages[1].bounds.minX, 0.001f)
        // 每页只含本图框内的实体与块引用
        assertEquals(2, pages[0].geometry.entityCount)
        assertEquals(1, pages[0].inserts.size)
        assertEquals(0, pages[0].inserts[0].entityIndex)
        assertEquals(2, pages[1].geometry.entityCount)
        assertEquals(1, pages[1].inserts.size)
    }

    @Test
    fun split_polylineFrames_createsPages() {
        val v = floatArrayOf(
            0f, 0f, 420f, 0f, 420f, 297f, 0f, 297f, 0f, 0f,
            500f, 0f, 920f, 0f, 920f, 297f, 500f, 297f, 500f, 0f,
        )
        val model = modelOf(
            geom(v, intArrayOf(EntityType.LWPOLYLINE.code, EntityType.LWPOLYLINE.code), intArrayOf(5, 5)),
            emptyMap(),
            emptyList(),
        )
        val pages = FrameSplitter.split(model)
        assertEquals(2, pages.size)
        assertEquals(0f, pages[0].bounds.minX, 0.001f)
        assertEquals(500f, pages[1].bounds.minX, 0.001f)
    }

    @Test
    fun split_fourLines_createsPages() {
        val v = floatArrayOf(
            // 图框 1：上、下、左、右
            0f, 297f, 420f, 297f,
            0f, 0f, 420f, 0f,
            0f, 0f, 0f, 297f,
            420f, 0f, 420f, 297f,
            // 图框 2
            500f, 297f, 920f, 297f,
            500f, 0f, 920f, 0f,
            500f, 0f, 500f, 297f,
            920f, 0f, 920f, 297f,
        )
        val model = modelOf(
            geom(v, IntArray(8) { EntityType.LINE.code }, IntArray(8) { 2 }),
            emptyMap(),
            emptyList(),
        )
        val pages = FrameSplitter.split(model)
        assertEquals(2, pages.size)
        assertEquals(0f, pages[0].bounds.minX, 0.001f)
        assertEquals(500f, pages[1].bounds.minX, 0.001f)
    }

    @Test
    fun split_singleFrame_returnsEmpty() {
        val (rv, rc) = a3Rect()
        val model = modelOf(
            geom(rv, intArrayOf(EntityType.LWPOLYLINE.code), rc),
            emptyMap(),
            emptyList(),
        )
        assertTrue(FrameSplitter.split(model).isEmpty())
    }

    @Test
    fun split_contentRespectsFrameOverlap() {
        val v = floatArrayOf(
            0f, 0f, 420f, 0f, 420f, 297f, 0f, 297f, 0f, 0f,
            500f, 0f, 920f, 0f, 920f, 297f, 500f, 297f, 500f, 0f,
            5000f, 5000f, 5001f, 5000f, // 远离图框的残留线
        )
        val model = modelOf(
            geom(v, intArrayOf(EntityType.LWPOLYLINE.code, EntityType.LWPOLYLINE.code, EntityType.LINE.code), intArrayOf(5, 5, 2)),
            emptyMap(),
            emptyList(),
        )
        val pages = FrameSplitter.split(model)
        assertEquals(2, pages.size)
        // 每页只含图框矩形本身，远处残留线不进入任何页
        assertEquals(1, pages[0].geometry.entityCount)
        assertEquals(1, pages[1].geometry.entityCount)
    }

    @Test
    fun split_readingOrder_leftToRightThenDown() {
        // 两行两列：上行 (0,500)/(500,500)，下行 (0,0)/(500,0)
        fun rect(x: Float, y: Float): FloatArray = floatArrayOf(
            x, y, x + 420f, y, x + 420f, y + 297f, x, y + 297f, x, y,
        )
        val v = ArrayList<Float>()
        for (b in listOf(rect(0f, 500f), rect(500f, 500f), rect(0f, 0f), rect(500f, 0f))) {
            for (f in b) v.add(f)
        }
        val model = modelOf(
            geom(v.toFloatArray(), IntArray(4) { EntityType.LWPOLYLINE.code }, IntArray(4) { 5 }),
            emptyMap(),
            emptyList(),
        )
        val pages = FrameSplitter.split(model)
        assertEquals(4, pages.size)
        assertEquals(0f, pages[0].bounds.minX, 0.001f)
        assertEquals(500f, pages[0].bounds.minY, 0.001f)
        assertEquals(500f, pages[1].bounds.minX, 0.001f)
        assertEquals(500f, pages[1].bounds.minY, 0.001f)
        assertEquals(0f, pages[2].bounds.minX, 0.001f)
        assertEquals(0f, pages[2].bounds.minY, 0.001f)
        assertEquals(500f, pages[3].bounds.minX, 0.001f)
        assertEquals(0f, pages[3].bounds.minY, 0.001f)
    }
}

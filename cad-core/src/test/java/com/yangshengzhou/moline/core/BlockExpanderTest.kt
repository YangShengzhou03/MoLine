package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockExpanderTest {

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

    @Test
    fun expand_emptyInserts_returnsSameModel() {
        val model = DrawingModel(
            geometry = geom(floatArrayOf(0f, 0f, 1f, 0f), intArrayOf(EntityType.LINE.code), intArrayOf(2)),
            layers = listOf(Layer(0, "0", 7)),
            blocks = emptyMap(),
            bounds = BoundingBox(0f, 0f, 1f, 0f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        assertSame(model, BlockExpander.expand(model))
    }

    @Test
    fun expand_insert_translatesVertices() {
        val blockGeom = geom(floatArrayOf(0f, 0f, 1f, 0f), intArrayOf(EntityType.LINE.code), intArrayOf(2))
        val model = DrawingModel(
            geometry = geom(floatArrayOf(10f, 20f), intArrayOf(EntityType.INSERT.code), intArrayOf(1)),
            layers = listOf(Layer(0, "0", 7)),
            blocks = mapOf("WIN" to BlockDefinition("WIN", 0f, 0f, blockGeom)),
            inserts = listOf(InsertRecord(0, "WIN", 100f, 50f, 1f, 1f, 0f)),
            bounds = BoundingBox(10f, 20f, 10f, 20f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        val out = BlockExpander.expand(model)
        assertEquals(1, out.entityCount)
        assertEquals(EntityType.LINE, out.geometry.typeOf(0))
        val v = out.geometry.vertices
        assertEquals(100f, v[0], 0.001f)
        assertEquals(50f, v[1], 0.001f)
        assertEquals(101f, v[2], 0.001f)
        assertEquals(50f, v[3], 0.001f)
        // 展开后保留 INSERT 记录，供 BOM 属性提取使用（渲染层不再读该字段）
        assertEquals(1, out.inserts.size)
        assertEquals(BoundingBox(100f, 50f, 101f, 50f), out.bounds)
    }

    @Test
    fun expand_insert_scalesAndRotates() {
        // 块内 10 长水平线，scaleX=2、rotation=90° 后应为竖直、长 20
        val blockGeom = geom(floatArrayOf(0f, 0f, 10f, 0f), intArrayOf(EntityType.LINE.code), intArrayOf(2))
        val model = DrawingModel(
            geometry = geom(floatArrayOf(1f, 1f), intArrayOf(EntityType.INSERT.code), intArrayOf(1)),
            layers = listOf(Layer(0, "0", 7)),
            blocks = mapOf("B" to BlockDefinition("B", 0f, 0f, blockGeom)),
            inserts = listOf(InsertRecord(0, "B", 0f, 0f, 2f, 2f, 90f)),
            bounds = BoundingBox(1f, 1f, 1f, 1f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        val out = BlockExpander.expand(model)
        val v = out.geometry.vertices
        assertEquals(0f, v[0], 0.01f)
        assertEquals(0f, v[1], 0.01f)
        assertEquals(0f, v[2], 0.01f)
        assertEquals(20f, v[3], 0.01f)
    }

    @Test
    fun expand_missingBlock_countsSkipped() {
        val model = DrawingModel(
            geometry = geom(floatArrayOf(1f, 1f), intArrayOf(EntityType.INSERT.code), intArrayOf(1)),
            layers = listOf(Layer(0, "0", 7)),
            blocks = emptyMap(),
            inserts = listOf(InsertRecord(0, "NOPE", 0f, 0f, 1f, 1f, 0f)),
            bounds = BoundingBox(1f, 1f, 1f, 1f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        val out = BlockExpander.expand(model)
        assertEquals(0, out.entityCount)
        assertEquals(1, out.skippedCount)
    }

    @Test
    fun expand_blockText_inheritsInsertLayer() {
        val blockGeom = geom(
            floatArrayOf(0f, 0f, 1f, 0f),
            intArrayOf(EntityType.LINE.code),
            intArrayOf(2),
            listOf(TextEntity(0, 0, "块内标注", 0f, 0f, 2f, 0f, 0, 7, 1f)),
        )
        val insertGeom = GeometryModel(
            vertices = floatArrayOf(0f, 0f),
            entityTypes = intArrayOf(EntityType.INSERT.code),
            entityOffsets = intArrayOf(0),
            entityCounts = intArrayOf(1),
            layerIds = intArrayOf(1),
            colorIndices = intArrayOf(7),
            lineWidths = floatArrayOf(0f),
            textEntities = emptyList(),
        )
        val model = DrawingModel(
            geometry = insertGeom,
            layers = listOf(Layer(0, "0", 7), Layer(1, "1", 7)),
            blocks = mapOf("B" to BlockDefinition("B", 0f, 0f, blockGeom)),
            inserts = listOf(InsertRecord(0, "B", 0f, 0f, 1f, 1f, 0f)),
            bounds = BoundingBox(0f, 0f, 1f, 0f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        val out = BlockExpander.expand(model)
        assertEquals(1, out.geometry.textEntities.size)
        assertEquals(-1, out.geometry.textEntities[0].entityIndex)
        assertEquals(1, out.geometry.textEntities[0].layerIndex)
    }

    @Test
    fun expand_insertAttribs_renderAsText() {
        val insertGeom = GeometryModel(
            vertices = floatArrayOf(0f, 0f),
            entityTypes = intArrayOf(EntityType.INSERT.code),
            entityOffsets = intArrayOf(0),
            entityCounts = intArrayOf(1),
            layerIds = intArrayOf(0),
            colorIndices = intArrayOf(7),
            lineWidths = floatArrayOf(0f),
            textEntities = emptyList(),
        )
        val model = DrawingModel(
            geometry = insertGeom,
            layers = listOf(Layer(0, "0", 7)),
            blocks = mapOf(
                "B" to BlockDefinition("B", 0f, 0f, geom(floatArrayOf(), intArrayOf(), intArrayOf())),
            ),
            inserts = listOf(
                InsertRecord(
                    0, "B", 0f, 0f, 1f, 1f, 0f,
                    attribs = listOf(
                        Attrib("名称", "双开门", 10f, 20f, 5f, 0f),
                        Attrib("隐藏", "不可见", 1f, 1f, 2f, 0f, invisible = true),
                    ),
                ),
            ),
            bounds = BoundingBox(0f, 0f, 1f, 1f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 1, 0),
        )
        val out = BlockExpander.expand(model)
        // 仅可见属性渲染为文字，不可见属性跳过
        assertEquals(1, out.geometry.textEntities.size)
        val t = out.geometry.textEntities[0]
        assertEquals("双开门", t.content)
        assertEquals(10f, t.insertX, 0.001f)
        assertEquals(20f, t.insertY, 0.001f)
        assertEquals(5f, t.height, 0.001f)
    }

    @Test
    fun expand_preservesPlainEntitiesAndTexts() {
        val blockGeom = geom(
            floatArrayOf(0f, 0f, 1f, 0f),
            intArrayOf(EntityType.LINE.code),
            intArrayOf(2),
            listOf(TextEntity(0, 0, "块内标注", 0f, 0f, 2f, 0f, 0, 7, 1f)),
        )
        val model = DrawingModel(
            geometry = geom(
                floatArrayOf(5f, 5f, 6f, 6f, 7f, 7f, 8f, 8f),
                intArrayOf(EntityType.LINE.code, EntityType.INSERT.code, EntityType.POINT.code),
                intArrayOf(2, 1, 1),
                listOf(TextEntity(0, 0, "普通文字", 5f, 5f, 1f, 0f, 0, 7, 1f)),
            ),
            layers = listOf(Layer(0, "0", 7)),
            blocks = mapOf("B" to BlockDefinition("B", 0f, 0f, blockGeom)),
            inserts = listOf(InsertRecord(1, "B", 10f, 0f, 1f, 1f, 0f)),
            bounds = BoundingBox(5f, 5f, 7f, 7f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 3, 0),
        )
        val out = BlockExpander.expand(model)
        assertEquals(3, out.entityCount)
        assertEquals(EntityType.LINE, out.geometry.typeOf(0))
        assertEquals(EntityType.LINE, out.geometry.typeOf(1))
        assertEquals(EntityType.POINT, out.geometry.typeOf(2))
        assertEquals(2, out.geometry.textEntities.size)
        assertEquals("普通文字", out.geometry.textEntities[0].content)
        assertEquals("块内标注", out.geometry.textEntities[1].content)
        assertEquals(10f, out.geometry.textEntities[1].insertX, 0.001f)
    }
}

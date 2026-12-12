package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LcgFormatTest {
    @Test
    fun roundTrip_preservesGeometry() {
        val b = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        val model = DrawingModel(
            geometry = GeometryModel(
                vertices = b,
                entityTypes = intArrayOf(EntityType.LINE.code, EntityType.CIRCLE.code),
                entityOffsets = intArrayOf(0, 2),
                entityCounts = intArrayOf(2, 2),
                layerIds = intArrayOf(0, 0),
                colorIndices = intArrayOf(7, 1),
                lineWidths = floatArrayOf(0f, 0f),
                textEntities = listOf(
                    TextEntity(0, 0, "测试", 1f, 2f, 3f, 0f, 0, 7, 1f, obliqueSkew = -0.25f, fontHint = 1),
                ),
                linetypeIds = intArrayOf(0, 1),
            ),
            layers = listOf(Layer(0, "0", 7)),
            blocks = emptyMap(),
            bounds = BoundingBox(0f, 0f, 10f, 10f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 2, 0),
            linetypes = listOf(floatArrayOf(), floatArrayOf(2f, -1f, 0f, -1f)),
        )
        val f = File.createTempFile("leafcad", ".lcg")
        try {
            LcgFormat.write(f, model)
            val back = LcgFormat.read(f)!!
            assertEquals(2, back.entityCount)
            assertEquals(b.size, back.geometry.vertices.size)
            assertEquals("测试", back.geometry.textEntities[0].content)
            assertEquals(7, back.geometry.colorIndices[0])
            assertEquals(1, back.geometry.colorIndices[1])
            // v6：线型表 + 实体线型序号 + 文字样式字段往返一致
            assertEquals(2, back.linetypes.size)
            assertEquals(1, back.geometry.linetypeIds[1])
            assertEquals(-0.25f, back.geometry.textEntities[0].obliqueSkew, 0.0001f)
            assertEquals(1, back.geometry.textEntities[0].fontHint)
        } finally {
            f.delete()
        }
    }

    @Test
    fun roundTrip_preservesLayersBlocksInserts() {
        val blockGeom = GeometryModel(
            vertices = floatArrayOf(0f, 0f, 1f, 0f),
            entityTypes = intArrayOf(EntityType.LINE.code),
            entityOffsets = intArrayOf(0),
            entityCounts = intArrayOf(2),
            layerIds = intArrayOf(0),
            colorIndices = intArrayOf(7),
            lineWidths = floatArrayOf(0f),
            textEntities = emptyList(),
        )
        val model = DrawingModel(
            geometry = GeometryModel(
                vertices = floatArrayOf(5f, 5f),
                entityTypes = intArrayOf(EntityType.POINT.code),
                entityOffsets = intArrayOf(0),
                entityCounts = intArrayOf(1),
                layerIds = intArrayOf(0),
                colorIndices = intArrayOf(2),
                lineWidths = floatArrayOf(0f),
                textEntities = emptyList(),
            ),
            layers = listOf(Layer(0, "墙体", 3, false), Layer(1, "标注", 7, true)),
            blocks = mapOf("WIN" to BlockDefinition("WIN", 0f, 0f, blockGeom)),
            inserts = listOf(InsertRecord(0, "WIN", 10f, 20f, 2f, 2f, 90f)),
            bounds = BoundingBox(5f, 5f, 5f, 5f),
            skippedCount = 3,
            stats = ParseStats("test", 0, 1, 3),
        )
        val f = File.createTempFile("leafcad_v2", ".lcg")
        try {
            LcgFormat.write(f, model)
            val back = LcgFormat.read(f)!!
            assertEquals(2, back.layers.size)
            assertEquals("墙体", back.layers[0].name)
            assertTrue(back.layers[1].isFrozen)
            assertEquals(1, back.blocks.size)
            assertEquals("WIN", back.blocks["WIN"]?.name)
            assertEquals(1, back.blocks["WIN"]?.model?.entityCount)
            assertEquals(1, back.inserts.size)
            assertEquals("WIN", back.inserts[0].blockName)
            assertEquals(90f, back.inserts[0].rotation, 0.001f)
            assertEquals(2f, back.inserts[0].scaleX, 0.001f)
        } finally {
            f.delete()
        }
    }

    @Test
    fun read_garbage_returnsNull() {
        val f = File.createTempFile("leafcad_bad", ".lcg")
        try {
            f.writeText("not a cad file")
            assertEquals(null, LcgFormat.read(f))
        } finally {
            f.delete()
        }
    }
}

package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.HatchLoops
import com.yangshengzhou.moline.core.Layer
import com.yangshengzhou.moline.core.ParseStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {

    private fun model(withHatch: Boolean = false): DrawingModel {
        val verts = if (withHatch) {
            floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        } else {
            floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f)
        }
        val types = intArrayOf(if (withHatch) EntityType.HATCH.code else EntityType.LWPOLYLINE.code)
        val geometry = GeometryModel(
            vertices = verts,
            entityTypes = types,
            entityOffsets = intArrayOf(0),
            entityCounts = intArrayOf(verts.size / 2),
            layerIds = intArrayOf(0),
            colorIndices = intArrayOf(256),
            lineWidths = floatArrayOf(0f),
            textEntities = emptyList(),
            hatchLoops = if (withHatch) {
                listOf(
                    HatchLoops(
                        entityIndex = 0,
                        loops = listOf(floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)),
                        solidFill = true,
                    ),
                )
            } else {
                emptyList()
            },
        )
        return DrawingModel(
            geometry = geometry,
            layers = listOf(Layer(0, "0", 7)),
            blocks = emptyMap(),
            bounds = BoundingBox(0f, 0f, 10f, 10f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 0),
        )
    }

    @Test
    fun pumpingVisibleCellsProducesTiles() {
        val scene = ModouScene(model(), cellsPerSide = 4)
        val rect = doubleArrayOf(-1.0, -1.0, 11.0, 11.0)
        scene.prepare(rect, 5.0, 5.0)
        assertTrue(scene.hasPending)
        val built = scene.pump(200)
        assertTrue(built > 0)
        assertEquals(0, scene.pendingCount)
        assertTrue(scene.pool.size > 0)
    }

    @Test
    fun tileHoldsPolylineSegmentsRelativeToOrigin() {
        val scene = ModouScene(model(), cellsPerSide = 2)
        val rect = doubleArrayOf(-1.0, -1.0, 11.0, 11.0)
        scene.prepare(rect, 5.0, 5.0)
        scene.pump(200)
        val cells = IntBag(8)
        scene.visibleCells(rect, cells)
        var segments = 0
        for (i in 0 until cells.size) {
            val tile = scene.tile(cells.data[i]) ?: continue
            for (chunk in tile.lines) segments += chunk.segmentCount
        }
        // 折线 (0,0)-(10,0)-(10,10) 被裁到 2x2 网格：横段与竖段各被中缝切成两截
        assertEquals(4, segments)
    }

    @Test
    fun solidHatchBecomesFillChunk() {
        val scene = ModouScene(model(withHatch = true), cellsPerSide = 2)
        val rect = doubleArrayOf(-1.0, -1.0, 11.0, 11.0)
        scene.prepare(rect, 5.0, 5.0)
        scene.pump(200)
        val cells = IntBag(8)
        scene.visibleCells(rect, cells)
        var tileWithFill: InkTile? = null
        for (i in 0 until cells.size) {
            val tile = scene.tile(cells.data[i]) ?: continue
            if (tile.fills.isNotEmpty()) {
                tileWithFill = tile
                break
            }
        }
        assertNotNull(tileWithFill)
        val chunk = tileWithFill!!.fills[0]
        assertEquals(1, chunk.loopStart.size)
        assertEquals(4, chunk.vertices.size / 2)
        // 填充不应同时被当成折线画一遍
        assertEquals(0, tileWithFill.lines.size)
    }

    @Test
    fun invalidateClearsPool() {
        val scene = ModouScene(model(), cellsPerSide = 2)
        val rect = doubleArrayOf(-1.0, -1.0, 11.0, 11.0)
        scene.prepare(rect, 5.0, 5.0)
        scene.pump(200)
        assertTrue(scene.pool.size > 0)
        scene.invalidate()
        assertEquals(0, scene.pool.size)
    }

    @Test
    fun hiddenLayerProducesEmptyTiles() {
        val scene = ModouScene(model(), cellsPerSide = 2)
        val rect = doubleArrayOf(-1.0, -1.0, 11.0, 11.0)
        scene.setHiddenLayers(setOf(0))
        scene.prepare(rect, 5.0, 5.0)
        scene.pump(200)
        val cells = IntBag(8)
        scene.visibleCells(rect, cells)
        var segments = 0
        for (i in 0 until cells.size) {
            val tile = scene.tile(cells.data[i]) ?: continue
            for (chunk in tile.lines) segments += chunk.segmentCount
        }
        assertEquals(0, segments)
    }
}

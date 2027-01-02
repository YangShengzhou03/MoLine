package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.Layer
import com.yangshengzhou.moline.core.ParseStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 性能相关行为的一致性测试：
 * 并行构建必须与串行得到完全相同的显示列表；图层开关只能失效受影响的瓦片。
 */
class IncrementalTest {

    private fun modelOf(
        vertices: FloatArray,
        layerIds: IntArray,
        layers: List<Layer>,
        bounds: BoundingBox = BoundingBox(0f, 0f, 100f, 100f),
    ): DrawingModel {
        val n = layerIds.size
        val offsets = IntArray(n) { it * 4 }
        val counts = IntArray(n) { 2 }
        val geometry = GeometryModel(
            vertices = vertices,
            entityTypes = IntArray(n) { EntityType.LINE.code },
            entityOffsets = offsets,
            entityCounts = counts,
            layerIds = layerIds,
            colorIndices = IntArray(n) { 256 },
            lineWidths = FloatArray(n) { 0f },
            textEntities = emptyList(),
        )
        return DrawingModel(
            geometry = geometry,
            layers = layers,
            blocks = emptyMap(),
            bounds = bounds,
            skippedCount = 0,
            stats = ParseStats("test", 0, 0),
        )
    }

    /** 图层 0 在左下角，图层 1 在右上角，两者所在格子互不重叠。 */
    private fun twoLayerModel(): DrawingModel = modelOf(
        vertices = floatArrayOf(0f, 5f, 10f, 5f, 90f, 95f, 95f, 95f),
        layerIds = intArrayOf(0, 1),
        layers = listOf(Layer(0, "A", 7), Layer(1, "B", 1)),
    )

    /** 40 条横竖线铺满整张图，每条都跨多格，用来放大并行的差异。 */
    private fun denseModel(): DrawingModel {
        val verts = ArrayList<Float>(40 * 4)
        val layers = ArrayList<Int>(40)
        for (i in 0 until 20) {
            val y = i * 5f
            verts.addAll(listOf(0f, y, 100f, y))
            layers.add(i % 2)
            val x = i * 5f
            verts.addAll(listOf(x, 0f, x, 100f))
            layers.add(i % 2)
        }
        return modelOf(
            vertices = verts.toFloatArray(),
            layerIds = layers.toIntArray(),
            layers = listOf(Layer(0, "A", 7), Layer(1, "B", 3)),
        )
    }

    private fun totalSegments(scene: ModouScene, rect: DoubleArray): Long {
        val cells = IntBag(64)
        scene.visibleCells(rect, cells)
        var total = 0L
        for (i in 0 until cells.size) {
            val tile = scene.tile(cells.data[i]) ?: continue
            for (chunk in tile.lines) total += chunk.segmentCount
        }
        return total
    }

    @Test
    fun parallelBuildMatchesSequential() {
        val rect = doubleArrayOf(-1.0, -1.0, 101.0, 101.0)

        val sequential = ModouScene(denseModel(), cellsPerSide = 6, parallelism = 1)
        sequential.prepare(rect, 50.0, 50.0)
        sequential.pump(5_000)
        val a = totalSegments(sequential, rect)
        assertEquals(0, sequential.pendingCount)

        val parallel = ModouScene(denseModel(), cellsPerSide = 6, parallelism = 4)
        parallel.prepare(rect, 50.0, 50.0)
        parallel.pump(5_000)
        val b = totalSegments(parallel, rect)
        assertEquals(0, parallel.pendingCount)

        sequential.close()
        parallel.close()
        assertTrue("并行构建应产出线段", a > 0)
        assertEquals("并行与串行的显示列表必须一致", a, b)
    }

    @Test
    fun layerToggleInvalidatesOnlyAffectedTiles() {
        val scene = ModouScene(twoLayerModel(), cellsPerSide = 4, parallelism = 1)
        val rect = doubleArrayOf(-1.0, -1.0, 101.0, 101.0)
        scene.prepare(rect, 50.0, 50.0)
        scene.pump(5_000)
        // 空格子不进砚池：4x4 里只有画出线的那几格占位
        val full = scene.pool.size
        assertTrue("空格子不应占砚池，实得 $full", full in 1..15)

        val aCell = scene.grid.cellIndex(scene.grid.cellX(5.0), scene.grid.cellY(5.0))
        val bCell = scene.grid.cellIndex(scene.grid.cellX(92.0), scene.grid.cellY(95.0))
        assertNotNull(scene.tile(aCell))
        val bTile = scene.tile(bCell)
        assertNotNull(bTile)
        assertTrue(bTile!!.segmentCount > 0)

        scene.setHiddenLayers(setOf(1))
        // 未被影响的格子原样保留（不重建、不清空）
        assertNotNull(scene.tile(aCell))
        // 受影响格子的瓦片被摘掉，等重新进入视口时按新状态重建
        assertNull(scene.tile(bCell))
        assertTrue(scene.pool.size < full)
        assertTrue(scene.invalidatedTiles > 0)

        scene.prepare(rect, 50.0, 50.0)
        scene.pump(5_000)
        // 图层 1 隐藏后这一格已经没有任何可见内容：重建结果为"空格"，继续不占池
        assertNull(scene.tile(bCell))
        assertNotNull(scene.tile(aCell))
        scene.close()
    }

    @Test
    fun entityStyleIsRenderedOncePerEntity() {
        val scene = ModouScene(denseModel(), cellsPerSide = 4, parallelism = 1)
        val rect = doubleArrayOf(-1.0, -1.0, 101.0, 101.0)
        scene.prepare(rect, 50.0, 50.0)
        scene.pump(5_000)
        // 40 个实体 × 16 个瓦片，样式池里只应有一份样式（同色同宽同线型的都指向同一个 id）
        assertEquals(1, scene.styles.size)
        scene.close()
    }
}

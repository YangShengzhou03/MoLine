package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.Layer
import com.yangshengzhou.moline.core.ParseStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerTest {

    private fun twoLineModel(): DrawingModel {
        // 0 号：水平线 (0,0)-(10,0)；1 号：竖直线 (10,0)-(10,10)，都在图层 0
        val verts = floatArrayOf(0f, 0f, 10f, 0f, 10f, 0f, 10f, 10f)
        val geometry = GeometryModel(
            vertices = verts,
            entityTypes = intArrayOf(EntityType.LINE.code, EntityType.LINE.code),
            entityOffsets = intArrayOf(0, 4),
            entityCounts = intArrayOf(2, 2),
            layerIds = intArrayOf(0, 0),
            colorIndices = intArrayOf(256, 256),
            lineWidths = floatArrayOf(0f, 0f),
            textEntities = emptyList(),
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
    fun picksNearestEntityWithinTolerance() {
        val model = twoLineModel()
        val scene = ModouScene(model, cellsPerSide = 2)
        val pick = ModouPicker.pick(model, scene.grid, 5.0, 0.2, toleranceWorld = 1.0)
        assertEquals(0, pick?.entityIndex)
        val distance = pick?.distance ?: 9.0f
        assertTrue(distance < 0.3f)
        val length = pick?.length ?: 0.0f
        assertEquals(10f, length, 1e-3f)
    }

    @Test
    fun returnsNullWhenNothingNearby() {
        val model = twoLineModel()
        val scene = ModouScene(model, cellsPerSide = 2)
        assertNull(ModouPicker.pick(model, scene.grid, 50.0, 50.0, toleranceWorld = 1.0))
    }

    @Test
    fun hiddenLayerIsNotPickable() {
        val model = twoLineModel()
        val scene = ModouScene(model, cellsPerSide = 2)
        assertNull(
            ModouPicker.pick(model, scene.grid, 5.0, 0.0, toleranceWorld = 1.0, hiddenLayers = setOf(0)),
        )
    }

    /** 真机复现用例：闭合图框折线，点在两条线中间、公差 5 个世界单位时必须能选中。 */
    @Test
    fun picksClosedPolylineFromBetweenTwoLines() {
        // 与 Moline 样例一致：外框 25..395 / 5..292，内框 30..390 / 10..287
        val verts = floatArrayOf(
            25f, 5f, 395f, 5f, 395f, 292f, 25f, 292f, 25f, 5f,
            30f, 10f, 390f, 10f, 390f, 287f, 30f, 287f, 30f, 10f,
        )
        val geometry = GeometryModel(
            vertices = verts,
            entityTypes = intArrayOf(EntityType.LWPOLYLINE.code, EntityType.LWPOLYLINE.code),
            entityOffsets = intArrayOf(0, 10),
            entityCounts = intArrayOf(5, 5),
            layerIds = intArrayOf(0, 0),
            colorIndices = intArrayOf(256, 256),
            lineWidths = floatArrayOf(0f, 0f),
            textEntities = emptyList(),
        )
        val model = DrawingModel(
            geometry = geometry,
            layers = listOf(Layer(0, "0", 7)),
            blocks = emptyMap(),
            bounds = BoundingBox(0f, 0f, 420f, 297f),
            skippedCount = 0,
            stats = ParseStats("test", 0, 0),
        )
        val scene = ModouScene(model, cellsPerSide = 24)
        // 屏幕 y=1615、缩放 2.2628、originY≈637 → 世界 y≈6.7，落在 5 与 10 之间
        val pick = ModouPicker.pick(model, scene.grid, 210.0, 6.7, toleranceWorld = 12f / 2.2628)
        assertEquals("应选中外框或内框", true, pick != null)
        assertTrue("拾取到的实体应是折线", pick!!.vertexCount == 5)
    }

    @Test
    fun snapsToNearestEndpointThenMidpoint() {
        val model = twoLineModel()
        val scene = ModouScene(model, cellsPerSide = 2)
        // 端点优先：靠近 (10,0) 的端点
        val end = ModouPicker.snap(model, scene.grid, 9.4, 0.4, toleranceWorld = 2.0)
        assertEquals(ModouPicker.Snap.Kind.ENDPOINT, end?.kind)
        assertEquals(10.0, end!!.x, 1e-6)
        assertEquals(0.0, end.y, 1e-6)
        // 线中点 (5,0) 附近，端点都够不着 → 中点
        val mid = ModouPicker.snap(model, scene.grid, 5.0, 0.3, toleranceWorld = 1.0)
        assertEquals(ModouPicker.Snap.Kind.MIDPOINT, mid?.kind)
        assertEquals(5.0, mid!!.x, 1e-6)
        // 远离所有顶点与中点 → null
        assertNull(ModouPicker.snap(model, scene.grid, 5.0, 5.0, toleranceWorld = 1.0))
    }

    @Test
    fun snapRespectsHiddenLayers() {
        val model = twoLineModel()
        val scene = ModouScene(model, cellsPerSide = 2)
        assertNull(
            ModouPicker.snap(model, scene.grid, 9.4, 0.4, toleranceWorld = 2.0, hiddenLayers = setOf(0)),
        )
    }
}

package com.yangshengzhou.moline.engine

import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import org.junit.Assert.assertEquals
import org.junit.Test

class MeasureMathTest {

    /** 构建最小 GeometryModel：单个实体，type = entityTypes[0]，顶点由调用方给定。 */
    private fun model(type: EntityType, verts: FloatArray): GeometryModel = GeometryModel(
        vertices = verts,
        entityTypes = intArrayOf(type.code),
        entityOffsets = intArrayOf(0),
        entityCounts = intArrayOf(verts.size / 2),
        layerIds = intArrayOf(0),
        colorIndices = intArrayOf(7),
        lineWidths = floatArrayOf(0f),
        textEntities = emptyList(),
    )

    @Test
    fun `length sums segments`() {
        val pts = floatArrayOf(0f, 0f, 3f, 0f, 3f, 4f)
        assertEquals(7f, MeasureMath.length(pts), 1e-4f)
    }

    @Test
    fun `length of two points is distance`() {
        assertEquals(5f, MeasureMath.length(floatArrayOf(0f, 0f, 3f, 4f)), 1e-4f)
    }

    @Test
    fun `length of single point is zero`() {
        assertEquals(0f, MeasureMath.length(floatArrayOf(1f, 1f)), 1e-4f)
        assertEquals(0f, MeasureMath.length(FloatArray(0)), 1e-4f)
    }

    @Test
    fun `format keeps two decimals`() {
        assertEquals("1234.50", MeasureMath.format(1234.5f))
        assertEquals("0.00", MeasureMath.format(0f))
    }

    @Test
    fun `format shows dash for non finite`() {
        assertEquals("--", MeasureMath.format(Float.NaN))
        assertEquals("-- mm", MeasureMath.formatUnit(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `formatUnit converts length`() {
        assertEquals("1000.00 mm", MeasureMath.formatUnit(1000f, MeasureUnit.MM))
        assertEquals("100.00 cm", MeasureMath.formatUnit(1000f, MeasureUnit.CM))
        assertEquals("1.00 m", MeasureMath.formatUnit(1000f, MeasureUnit.M))
        assertEquals("39.37 in", MeasureMath.formatUnit(1000f, MeasureUnit.IN))
    }

    @Test
    fun `formatUnit decimals respected`() {
        assertEquals("1 m", MeasureMath.formatUnit(1000f, MeasureUnit.M, decimals = 0))
        assertEquals("12.3 mm", MeasureMath.formatUnit(12.34f, MeasureUnit.MM, decimals = 1))
    }

    @Test
    fun `unit fromName fallback`() {
        assertEquals(MeasureUnit.MM, MeasureUnit.fromName(null))
        assertEquals(MeasureUnit.IN, MeasureUnit.fromName("in"))
        assertEquals(MeasureUnit.M, MeasureUnit.fromName("M"))
    }

    @Test
    fun `diameter of tessellated circle`() {
        // 72 段内接多边形逼近半径 25 的圆，质心到最远顶点 = 半径 → 直径 50
        val n = 72
        val verts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = (i * 2.0 * Math.PI / n)
            verts[i * 2] = (25.0 * Math.cos(a)).toFloat()
            verts[i * 2 + 1] = (25.0 * Math.sin(a)).toFloat()
        }
        assertEquals(50f, MeasureMath.diameter(model(EntityType.CIRCLE, verts), 0), 0.05f)
    }

    @Test
    fun `diameter of ellipse is major axis`() {
        // 包围盒 40 × 20 → 长轴直径 40
        val verts = floatArrayOf(-20f, -10f, 20f, -10f, 20f, 10f, -20f, 10f)
        assertEquals(40f, MeasureMath.diameter(model(EntityType.ELLIPSE, verts), 0), 1e-4f)
    }

    @Test
    fun `diameter rejects non circle types and small vertex counts`() {
        val line = floatArrayOf(0f, 0f, 10f, 10f)
        assertEquals(0f, MeasureMath.diameter(model(EntityType.LINE, line), 0), 1e-4f)
        assertEquals(0f, MeasureMath.diameter(model(EntityType.CIRCLE, line), 0), 1e-4f)
        assertEquals(0f, MeasureMath.diameter(null, 0), 1e-4f)
        assertEquals(0f, MeasureMath.diameter(model(EntityType.CIRCLE, line), -1), 1e-4f)
    }

    // ---- 面积 / 周长 / 点到线距离 / 捕捉 ----

    /** 多实体最小模型。 */
    private fun modelOf(entities: List<Pair<EntityType, FloatArray>>): GeometryModel {
        val verts = ArrayList<Float>()
        val types = ArrayList<Int>()
        val offsets = ArrayList<Int>()
        val counts = ArrayList<Int>()
        for ((type, pts) in entities) {
            offsets.add(verts.size)
            for (v in pts) verts.add(v)
            types.add(type.code)
            counts.add(pts.size / 2)
        }
        val n = entities.size
        return GeometryModel(
            vertices = verts.toFloatArray(),
            entityTypes = types.toIntArray(),
            entityOffsets = offsets.toIntArray(),
            entityCounts = counts.toIntArray(),
            layerIds = IntArray(n),
            colorIndices = IntArray(n) { 7 },
            lineWidths = FloatArray(n),
            textEntities = emptyList(),
        )
    }

    @Test
    fun `polygon area of square`() {
        val square = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        assertEquals(100f, MeasureMath.polygonArea(square), 1e-3f)
    }

    @Test
    fun `polygon area of triangle`() {
        val tri = floatArrayOf(0f, 0f, 10f, 0f, 0f, 5f)
        assertEquals(25f, MeasureMath.polygonArea(tri), 1e-3f)
    }

    @Test
    fun `polygon area needs three points`() {
        assertEquals(0f, MeasureMath.polygonArea(floatArrayOf(0f, 0f, 10f, 0f)), 1e-4f)
        assertEquals(0f, MeasureMath.polygonArea(FloatArray(0)), 1e-4f)
    }

    @Test
    fun `polyline length open and closed`() {
        val three = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f)
        assertEquals(20f, MeasureMath.polylineLength(three, closed = false), 1e-3f)
        // 闭合段 (10,10)→(0,0) = 10√2
        assertEquals(20f + 10f * kotlin.math.sqrt(2f), MeasureMath.polylineLength(three, closed = true), 1e-3f)
        // 两点闭合无第三点，退化为开放长度
        assertEquals(10f, MeasureMath.polylineLength(floatArrayOf(0f, 0f, 10f, 0f), closed = true), 1e-4f)
    }

    @Test
    fun `distance to entity perpendicular and endpoint`() {
        val g = modelOf(listOf(EntityType.LINE to floatArrayOf(0f, 0f, 10f, 0f)))
        val mid = MeasureMath.distanceToEntity(g, 0, 5f, 3f)
        assertEquals(3f, mid.distance, 1e-3f)
        assertEquals(5f, mid.x, 1e-3f)
        assertEquals(0f, mid.y, 1e-3f)
        // 延长线外：最近点为端点
        val beyond = MeasureMath.distanceToEntity(g, 0, 14f, 0f)
        assertEquals(4f, beyond.distance, 1e-3f)
        assertEquals(10f, beyond.x, 1e-3f)
    }

    @Test
    fun `distance to circle closes last segment`() {
        val n = 72
        val verts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = i * 2.0 * Math.PI / n
            verts[i * 2] = (10.0 * Math.cos(a)).toFloat()
            verts[i * 2 + 1] = (10.0 * Math.sin(a)).toFloat()
        }
        val g = modelOf(listOf(EntityType.CIRCLE to verts))
        // 点到圆心距离 20 → 到圆周距离约 10
        val d = MeasureMath.distanceToEntity(g, 0, 20f, 0f)
        assertEquals(10f, d.distance, 0.05f)
    }

    @Test
    fun `distance to invalid entity is max`() {
        val g = modelOf(listOf(EntityType.LINE to floatArrayOf(0f, 0f, 1f, 0f)))
        assertEquals(Float.MAX_VALUE, MeasureMath.distanceToEntity(g, -1, 0f, 0f).distance, 0f)
        assertEquals(Float.MAX_VALUE, MeasureMath.distanceToEntity(g, 5, 0f, 0f).distance, 0f)
    }

    @Test
    fun `snap finds endpoint midpoint center and intersection`() {
        val lineA = floatArrayOf(0f, 0f, 10f, 0f)
        // 非对称线段：与 lineA 交于 (6.375, 0)，其中点 (6.5, 1) 不与之重合
        val lineB = floatArrayOf(6f, -3f, 7f, 5f)
        val g = modelOf(listOf(EntityType.LINE to lineA, EntityType.LINE to lineB))
        // 端点
        val end = MeasureMath.snapPoint(g, 0.2f, 0.2f, 1f)
        assertEquals(MeasureMath.SnapKind.ENDPOINT, end?.kind)
        assertEquals(0f, end!!.x, 1e-4f)
        // 中点
        val mid = MeasureMath.snapPoint(g, 5f, 0.4f, 1f)
        assertEquals(MeasureMath.SnapKind.MIDPOINT, mid?.kind)
        assertEquals(5f, mid!!.x, 1e-4f)
        // 交点
        val inter = MeasureMath.snapPoint(g, 6.4f, 0.1f, 0.5f)
        assertEquals(MeasureMath.SnapKind.INTERSECTION, inter?.kind)
        assertEquals(6.375f, inter!!.x, 1e-3f)
        assertEquals(0f, inter.y, 1e-3f)
    }

    @Test
    fun `snap finds circle center`() {
        val n = 40
        val verts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = i * 2.0 * Math.PI / n
            verts[i * 2] = 20f + (5f * Math.cos(a)).toFloat()
            verts[i * 2 + 1] = 20f + (5f * Math.sin(a)).toFloat()
        }
        val g = modelOf(listOf(EntityType.CIRCLE to verts))
        val c = MeasureMath.snapPoint(g, 20.2f, 20.1f, 1f)
        assertEquals(MeasureMath.SnapKind.CENTER, c?.kind)
        assertEquals(20f, c!!.x, 0.05f)
        assertEquals(20f, c.y, 0.05f)
    }

    @Test
    fun `snap returns null when nothing near`() {
        val g = modelOf(listOf(EntityType.LINE to floatArrayOf(0f, 0f, 10f, 0f)))
        assertEquals(null, MeasureMath.snapPoint(g, 100f, 100f, 1f))
        assertEquals(null, MeasureMath.snapPoint(g, 5f, 0f, 0f))
        assertEquals(null, MeasureMath.snapPoint(modelOf(emptyList()), 0f, 0f, 1f))
    }

    @Test
    fun `formatArea converts squared unit`() {
        assertEquals("1000000.00 mm²", MeasureMath.formatArea(1_000_000f, MeasureUnit.MM))
        assertEquals("10000.00 cm²", MeasureMath.formatArea(1_000_000f, MeasureUnit.CM))
        assertEquals("1.00 m²", MeasureMath.formatArea(1_000_000f, MeasureUnit.M))
        assertEquals("-- mm²", MeasureMath.formatArea(Float.NaN, MeasureUnit.MM))
    }
}

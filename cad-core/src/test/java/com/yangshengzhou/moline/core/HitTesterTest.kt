package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitTesterTest {

    private fun model(vararg entities: Entity): GeometryModel {
        val vertices = ArrayList<Float>()
        val types = ArrayList<Int>()
        val offsets = ArrayList<Int>()
        val counts = ArrayList<Int>()
        val layers = ArrayList<Int>()
        val colors = ArrayList<Int>()
        val widths = ArrayList<Float>()
        for (e in entities) {
            offsets.add(vertices.size / 2)
            for (p in e.points) {
                vertices.add(p.first)
                vertices.add(p.second)
            }
            counts.add(e.points.size)
            types.add(e.type.code)
            layers.add(0)
            colors.add(1)
            widths.add(0f)
        }
        return GeometryModel(
            vertices = vertices.toFloatArray(),
            entityTypes = types.toIntArray(),
            entityOffsets = offsets.toIntArray(),
            entityCounts = counts.toIntArray(),
            layerIds = layers.toIntArray(),
            colorIndices = colors.toIntArray(),
            lineWidths = widths.toFloatArray(),
            textEntities = emptyList(),
        )
    }

    private data class Entity(val type: EntityType, val points: List<Pair<Float, Float>>)

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        Entity(EntityType.LINE, listOf(x1 to y1, x2 to y2))

    private fun circle(cx: Float, cy: Float, r: Float): Entity {
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0 until 8) {
            val a = Math.toDegrees((i * Math.PI / 4)).toFloat()
            pts.add((cx + r * kotlin.math.cos(a)) to (cy + r * kotlin.math.sin(a)))
        }
        pts.add(pts[0])
        return Entity(EntityType.CIRCLE, pts)
    }

    @Test
    fun `picks nearest point on line`() {
        val g = model(line(0f, 0f, 10f, 0f))
        val hit = HitTester.pick(g, 5f, 0.5f, 1f)
        assertNotNull(hit)
        assertEquals(0, hit!!.entityIndex)
        assertEquals(EntityType.LINE, hit.type)
        assertEquals(0.5f, hit.distance, 1e-3f)
        assertEquals(10f, hit.length, 1e-3f)
    }

    @Test
    fun `returns null outside tolerance`() {
        val g = model(line(0f, 0f, 10f, 0f))
        assertNull(HitTester.pick(g, 5f, 5f, 1f))
    }

    @Test
    fun `picks closest among candidates`() {
        val g = model(
            line(0f, 0f, 10f, 0f),
            line(0f, 8f, 10f, 8f),
        )
        val hit = HitTester.pick(g, 5f, 1f, 2f)
        assertNotNull(hit)
        assertEquals(0, hit!!.entityIndex)
    }

    @Test
    fun `picks circle by sampled polyline`() {
        val g = model(circle(0f, 0f, 5f))
        val hit = HitTester.pick(g, 5f, 0f, 1f)
        assertNotNull(hit)
        assertEquals(EntityType.CIRCLE, hit!!.type)
        assertTrue(hit.length > 0f)
    }

    @Test
    fun `single point entity picks`() {
        val g = model(Entity(EntityType.POINT, listOf(3f to 4f)))
        val hit = HitTester.pick(g, 3.2f, 4.1f, 0.5f)
        assertNotNull(hit)
        assertEquals(EntityType.POINT, hit!!.type)
    }
}

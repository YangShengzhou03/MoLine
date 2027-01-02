package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.EntityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HpglParserTest {

    @Test
    fun parsesPenDownSegmentsAndBounds() {
        val plt = "IN;SP1;PU0,0;PD1000,0;PD1000,1000;PD0,0;PU;"
        val model = HpglParser.parse(plt.toByteArray())
        assertTrue(model.entityCount > 0)
        for (i in 0 until model.entityCount) {
            val t = model.geometry.typeOf(i)
            assertTrue(
                "意外的实体类型 $t",
                t == EntityType.LINE || t == EntityType.LWPOLYLINE || t == EntityType.POLYLINE,
            )
        }
        // 1000 HPGL 单位 × 0.025 = 25mm
        assertTrue(model.bounds.width > 0f)
        assertTrue(model.bounds.height > 0f)
        assertEquals(25f, model.bounds.width, 0.01f)
        assertEquals(25f, model.bounds.height, 0.01f)
    }

    @Test
    fun parsesCircleWithUnitConversion() {
        val model = HpglParser.parse("PU5000,5000;PD;CI500;".toByteArray())
        var hasCircle = false
        for (i in 0 until model.entityCount) {
            if (model.geometry.typeOf(i) == EntityType.CIRCLE) hasCircle = true
        }
        assertTrue("应包含 CIRCLE 实体", hasCircle)
        // 圆心 (5000×0.025, 5000×0.025) = (125,125)，半径 500×0.025 = 12.5
        assertEquals(112.5f, model.bounds.minX, 0.1f)
        assertEquals(137.5f, model.bounds.maxX, 0.1f)
        assertEquals(112.5f, model.bounds.minY, 0.1f)
        assertEquals(137.5f, model.bounds.maxY, 0.1f)
    }

    @Test
    fun parsesArcAsPolyline() {
        // 圆心绝对 (1000,0)，起点当前点 (0,0)，顺时针扫角 90°
        val model = HpglParser.parse("PU0,0;PD;AA1000,0,90;".toByteArray())
        assertTrue(model.entityCount > 0)
        var hasPolyline = false
        for (i in 0 until model.entityCount) {
            val t = model.geometry.typeOf(i)
            if (t == EntityType.LWPOLYLINE || t == EntityType.POLYLINE) hasPolyline = true
        }
        assertTrue("圆弧应离散为折线实体", hasPolyline)
        // 半径 25mm，从 (0,0) 到 (25,25)
        assertEquals(0f, model.bounds.minX, 0.1f)
        assertEquals(25f, model.bounds.maxY, 0.1f)
    }

    @Test
    fun emptyAndGarbageInputDoNotThrow() {
        assertNotNull(HpglParser.parse(ByteArray(0)))
        assertNotNull(HpglParser.parse("!!!@@@###\$\$\$".toByteArray()))
        // 缺参数 / 坐标非法：安全跳过，不抛异常
        assertNotNull(HpglParser.parse("PUa,b;PD;,;CI;AAx;y;".toByteArray()))
        assertTrue(HpglParser.parse(ByteArray(0)).entityCount == 0)
    }
}

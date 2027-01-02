package com.yangshengzhou.moline.modou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTest {

    private fun camera(w: Float = 1000f, h: Float = 2000f): ModouCamera =
        ModouCamera().apply {
            viewWidth = w
            viewHeight = h
            setScale(2.0)
            originX = 100.0
            originY = 500.0
        }

    @Test
    fun screenTransformRoundTrip() {
        val c = camera()
        val sx = c.screenX(150.0)
        val sy = c.screenY(400.0)
        assertEquals(100f, sx, 1e-3f)   // (150-100)*2
        assertEquals(200f, sy, 1e-3f)   // (500-400)*2
        assertEquals(150.0, c.worldX(sx), 1e-9)
        assertEquals(400.0, c.worldY(sy), 1e-9)
    }

    @Test
    fun zoomKeepsAnchorWorldPoint() {
        val c = camera()
        val anchorX = 321f
        val anchorY = 777f
        val wx = c.worldX(anchorX)
        val wy = c.worldY(anchorY)
        c.zoomBy(3.7, anchorX, anchorY)
        assertEquals(wx, c.worldX(anchorX), 1e-6)
        assertEquals(wy, c.worldY(anchorY), 1e-6)
    }

    @Test
    fun panIsReversible() {
        val c = camera()
        c.panByPx(40f, -25f)
        c.panByPx(-40f, 25f)
        assertEquals(100.0, c.originX, 1e-9)
        assertEquals(500.0, c.originY, 1e-9)
    }

    @Test
    fun fitFillsViewAndKeepsAspect() {
        val c = camera()
        c.fit(-50.0, -50.0, 450.0, 250.0)
        assertTrue(c.scale > 0.0)
        // 图纸四角都应落在视口之内
        assertTrue(c.screenX(-50.0) >= 0f)
        assertTrue(c.screenX(450.0) <= 1000f)
        assertTrue(c.screenY(250.0) >= 0f)
        assertTrue(c.screenY(-50.0) <= 2000f)
        // 水平方向应该已经贴边（留白 6%）
        assertEquals(1000f * 0.06f, c.screenX(-50.0), 1f)
    }

    @Test
    fun actualSizeUsesOneUnitPerPixelAndCentersPoint() {
        val c = camera()
        c.actualSize(12_000.0, 8_000.0)
        // 100% = 1 图纸单位 1 像素
        assertEquals(1.0, c.scale, 1e-12)
        // 目标点落在视口中心
        assertEquals(500f, c.screenX(12_000.0), 1e-3f)
        assertEquals(1000f, c.screenY(8_000.0), 1e-3f)
        // 可见范围就是视口大小，比整图小得多，需要构建的瓦片随之减少
        val rect = DoubleArray(4)
        c.visibleRect(rect)
        assertEquals(1000.0, rect[2] - rect[0], 1e-6)
        assertEquals(2000.0, rect[3] - rect[1], 1e-6)
    }

    @Test
    fun visibleRectMatchesCameraMath() {
        val c = camera()
        val rect = DoubleArray(4)
        c.visibleRect(rect)
        assertEquals(100.0, rect[0], 1e-9)
        assertEquals(500.0, rect[3], 1e-9)
        assertEquals(100.0 + 1000 / 2.0, rect[2], 1e-9)
        assertEquals(500.0 - 2000 / 2.0, rect[1], 1e-9)
    }

    @Test
    fun hugeCoordinatesKeepPixelPrecision() {
        // 测绘坐标（1e7 量级）：float 直接乘会抖，double 相对瓦片原点不会
        val c = camera()
        c.originX = 12_345_678.901
        c.originY = 8_765_432.123
        c.setScale(0.5)
        val wx = c.worldX(500f)
        val dy = c.screenY(c.worldY(500f))
        assertEquals(500f, dy, 1e-3f)
        assertEquals(0f, c.screenX(wx) - 500f, 1e-3f)
    }
}

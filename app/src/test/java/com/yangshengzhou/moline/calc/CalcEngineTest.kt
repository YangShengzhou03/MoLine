package com.yangshengzhou.moline.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class CalcEngineTest {

    @Test
    fun `length conversion`() {
        assertEquals(1000.0, CalcEngine.convert(1.0, CalcEngine.ConvertKind.LENGTH, "m", "mm"), 1e-9)
        assertEquals(1.0, CalcEngine.convert(1000.0, CalcEngine.ConvertKind.LENGTH, "mm", "m"), 1e-9)
        assertEquals(25.4, CalcEngine.convert(1.0, CalcEngine.ConvertKind.LENGTH, "in", "mm"), 1e-9)
    }

    @Test
    fun `extended units`() {
        assertEquals(1e-3, CalcEngine.convert(1.0, CalcEngine.ConvertKind.LENGTH, "μm", "mm"), 1e-12)
        assertEquals(914.4, CalcEngine.convert(1.0, CalcEngine.ConvertKind.LENGTH, "yd", "mm"), 1e-9)
        assertEquals(645.16, CalcEngine.convert(1.0, CalcEngine.ConvertKind.AREA, "in²", "mm²"), 1e-9)
        // 1 亩 = 666.667 m²
        assertEquals(666.6667, CalcEngine.convert(1.0, CalcEngine.ConvertKind.AREA, "mu", "m²"), 1e-3)
        // 1 mil = 1/6400 圆周 = 0.05625°，即 1° = 17.78 mil
        assertEquals(17.7777778, CalcEngine.convert(1.0, CalcEngine.ConvertKind.ANGLE, "deg", "mil"), 1e-6)
    }

    @Test
    fun `area conversion`() {
        assertEquals(10000.0, CalcEngine.convert(1.0, CalcEngine.ConvertKind.AREA, "ha", "m²"), 1e-9)
        assertEquals(100.0, CalcEngine.convert(1.0, CalcEngine.ConvertKind.AREA, "cm²", "mm²"), 1e-9)
    }

    @Test
    fun `angle conversion`() {
        assertEquals(180.0, CalcEngine.convert(PI, CalcEngine.ConvertKind.ANGLE, "rad", "deg"), 1e-9)
        assertEquals(100.0, CalcEngine.convert(90.0, CalcEngine.ConvertKind.ANGLE, "deg", "grad"), 1e-9)
    }

    @Test
    fun `polar and azimuth`() {
        assertEquals(10.0, CalcEngine.polarX(0.0, 0.0, 10.0, 90.0), 1e-9)
        assertEquals(10.0, CalcEngine.polarY(0.0, 0.0, 10.0, 0.0), 1e-9)
        assertEquals(0.0, CalcEngine.azimuthDeg(0.0, 0.0, 0.0, 10.0), 1e-9)
        assertEquals(90.0, CalcEngine.azimuthDeg(0.0, 0.0, 10.0, 0.0), 1e-9)
    }

    @Test
    fun `units list non empty`() {
        assertEquals(10, CalcEngine.units(CalcEngine.ConvertKind.LENGTH).size)
        assertEquals(8, CalcEngine.units(CalcEngine.ConvertKind.AREA).size)
        assertEquals(4, CalcEngine.units(CalcEngine.ConvertKind.ANGLE).size)
    }

    @Test
    fun `scale conversion`() {
        assertEquals(5000.0, CalcEngine.scaleActual(10.0, 500.0), 1e-9)
        assertEquals(10.0, CalcEngine.scaleMap(5000.0, 500.0), 1e-9)
        assertEquals(500.0, CalcEngine.parseScaleRatio("1:500")!!, 1e-9)
        assertEquals(500.0, CalcEngine.parseScaleRatio("500")!!, 1e-9)
        assertEquals(200.0, CalcEngine.parseScaleRatio("1/200")!!, 1e-9)
        assertNull(CalcEngine.parseScaleRatio("abc"))
        assertNull(CalcEngine.parseScaleRatio("0"))
    }

    @Test
    fun `dms conversion`() {
        assertEquals(45.5055555556, CalcEngine.dmsToDeg(45, 30, 20.0), 1e-9)
        val dms = CalcEngine.degToDms(45.5055555556)
        assertEquals(45, dms.deg)
        assertEquals(30, dms.min)
        assertEquals(20.0, dms.sec, 1e-6)
        // 负号属于整个角度：-45°30′ = -45.5°，分秒取绝对值。
        assertEquals(-45.5, CalcEngine.dmsToDeg(-45, 30, 0.0), 1e-9)
        assertEquals(45.5055555556, CalcEngine.dmsToDeg(45.0, 30.0, 20.0), 1e-9)
        assertEquals(-45.5055555556, CalcEngine.dmsToDeg(-45.0, 30.0, 20.0), 1e-9)
        assertEquals(0.5, CalcEngine.dmsToDeg(0, 30, 0.0), 1e-9)
        assertEquals(45.5055555556, CalcEngine.parseDms("45:30:20")!!, 1e-9)
        assertEquals(45.5055555556, CalcEngine.parseDms("45°30'20\"")!!, 1e-9)
        assertEquals(45.5, CalcEngine.parseDms("45:30")!!, 1e-9)
        assertEquals(45.5, CalcEngine.parseDms("45.5°")!!, 1e-9)
        assertNull(CalcEngine.parseDms(""))
        assertNull(CalcEngine.parseDms("abc"))
    }

    @Test
    fun `geometry helpers`() {
        assertEquals(5.0, CalcEngine.lawOfCosines(3.0, 4.0, 90.0)!!, 1e-9)
        assertEquals(6.0, CalcEngine.triangleArea(3.0, 4.0, 5.0)!!, 1e-9)
        assertEquals(36.8698976458, CalcEngine.angleBySides(3.0, 4.0, 5.0)!!, 1e-9)
        assertNull(CalcEngine.triangleArea(1.0, 2.0, 10.0))
        assertEquals(6.0, CalcEngine.triangleAreaSas(3.0, 4.0, 90.0), 1e-9)
        assertEquals(10.0 * PI, CalcEngine.arcLength(10.0, 180.0)!!, 1e-9)
        assertEquals(50.0 * PI, CalcEngine.sectorArea(10.0, 180.0)!!, 1e-9)
        assertEquals(100.0 * PI, CalcEngine.circleArea(10.0), 1e-9)
        assertEquals(20.0 * PI, CalcEngine.circleCircumference(10.0), 1e-9)
    }

    @Test
    fun `steel weight`() {
        assertEquals(0.6165, CalcEngine.steelRoundKgPerM(10.0), 1e-9)
        assertEquals(7.85, CalcEngine.steelPlateKg(1000.0, 1000.0, 1.0), 1e-9)
        assertEquals(5.5485, CalcEngine.steelPipeKgPerM(50.0, 5.0), 1e-9)
    }

    @Test
    fun `expression basics`() {
        assertEquals(14.0, CalcEngine.evalExpression("2+3*4")!!, 1e-9)
        assertEquals(20.0, CalcEngine.evalExpression("(2+3)*4")!!, 1e-9)
        assertEquals(512.0, CalcEngine.evalExpression("2^3^2")!!, 1e-9)
        assertEquals(8.25, CalcEngine.evalExpression("2^-3+8.125")!!, 1e-9)
        assertEquals(1000.0, CalcEngine.evalExpression("1e3")!!, 1e-9)
        assertEquals(14.0, CalcEngine.evalExpression("2(3+4)")!!, 1e-9)
        assertEquals(2.0 * PI, CalcEngine.evalExpression("2pi")!!, 1e-9)
        assertEquals(0.5, CalcEngine.evalExpression("50%")!!, 1e-9)
        assertEquals(120.0, CalcEngine.evalExpression("5!")!!, 1e-9)
        assertEquals(-7.0, CalcEngine.evalExpression("-3+2*-2")!!, 1e-9)
        assertEquals(2.0 * PI, CalcEngine.evalExpression("2π")!!, 1e-9)
    }

    @Test
    fun `expression functions`() {
        assertEquals(0.5, CalcEngine.evalExpression("sin(30)")!!, 1e-9)
        assertEquals(0.5, CalcEngine.evalExpression("cos(60)")!!, 1e-9)
        assertEquals(1.0, CalcEngine.evalExpression("tan(45)")!!, 1e-9)
        assertEquals(30.0, CalcEngine.evalExpression("asin(0.5)")!!, 1e-9)
        assertEquals(60.0, CalcEngine.evalExpression("acos(0.5)")!!, 1e-9)
        assertEquals(45.0, CalcEngine.evalExpression("atan(1)")!!, 1e-9)
        assertEquals(4.0, CalcEngine.evalExpression("sqrt(16)")!!, 1e-9)
        assertEquals(3.0, CalcEngine.evalExpression("cbrt(27)")!!, 1e-9)
        assertEquals(2.0, CalcEngine.evalExpression("ln(e^2)")!!, 1e-9)
        assertEquals(2.0, CalcEngine.evalExpression("log(100)")!!, 1e-9)
        assertEquals(3.0, CalcEngine.evalExpression("log2(8)")!!, 1e-9)
        assertEquals(5.0, CalcEngine.evalExpression("abs(-5)")!!, 1e-9)
        assertEquals(1.0, CalcEngine.evalExpression("exp(0)")!!, 1e-9)
        assertEquals(1.0, CalcEngine.evalExpression("floor(1.9)")!!, 1e-9)
        assertEquals(2.0, CalcEngine.evalExpression("ceil(1.1)")!!, 1e-9)
        assertEquals(2.0, CalcEngine.evalExpression("round(1.6)")!!, 1e-9)
    }

    @Test
    fun `expression full-width symbols`() {
        assertEquals(10.0, CalcEngine.evalExpression("18÷3＋2×2")!!, 1e-9)
        assertEquals(5.0, CalcEngine.evalExpression("（2＋3）")!!, 1e-9)
    }

    @Test
    fun `expression errors`() {
        assertNull(CalcEngine.evalExpression(""))
        assertNull(CalcEngine.evalExpression("   "))
        assertNull(CalcEngine.evalExpression("1/0"))
        assertNull(CalcEngine.evalExpression("sqrt(-1)"))
        assertNull(CalcEngine.evalExpression("ln(0)"))
        assertNull(CalcEngine.evalExpression("asin(2)"))
        assertNull(CalcEngine.evalExpression("2+"))
        assertNull(CalcEngine.evalExpression("(2+3"))
        assertNull(CalcEngine.evalExpression("foo(3)"))
        assertNull(CalcEngine.evalExpression("2^^3"))
    }

    @Test
    fun `format dms`() {
        assertEquals("45°30'20.000\"", CalcEngine.formatDms(45.5055555556, 3))
        assertNotNull(CalcEngine.formatDms(-1.5, 2))
    }

    @Test
    fun `format number`() {
        // 通过公开行为间接覆盖：大数值表达式
        val v = CalcEngine.evalExpression("1e15")
        assertEquals(true, v != null && abs(v - 1e15) < 1.0)
    }
}

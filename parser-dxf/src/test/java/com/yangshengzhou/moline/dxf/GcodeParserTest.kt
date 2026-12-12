package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.EntityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GcodeParserTest {

    private fun parse(vararg lines: String): com.yangshengzhou.moline.core.DrawingModel =
        GcodeParser.parse(lines.joinToString("\n").toByteArray())

    @Test
    fun absoluteCoordinates_produceLinesWithBounds() {
        val model = parse("G21 G90", "G0 X0 Y0", "G1 X100 Y0", "G1 X100 Y100")
        // G0 X0 Y0 与起点重合被跳过，其余两段为直线
        assertEquals(2, model.entityCount)
        assertTrue(model.geometry.entityTypes.all { it == EntityType.LINE.code })
        assertTrue(model.bounds.width > 0f)
        assertTrue(model.bounds.height > 0f)
        assertEquals(100f, model.bounds.width, 0.01f)
        assertEquals(100f, model.bounds.height, 0.01f)
        assertEquals("NC", model.stats.format)
        assertEquals(0, model.skippedCount)
    }

    @Test
    fun incrementalAndArcs_producePolyline() {
        val model = parse(
            "G21 G91",
            "G0 X0 Y0",
            "G1 X10 Y0",
            "G2 X-10 Y-10 I-10 J0", // IJK 四分之一圆（顺时针）
            "G3 X10 Y10 I10 J0",    // IJK 四分之三圆（逆时针）
            "G2 X10 Y0 R10",         // R 半径方式（顺时针）
        )
        assertTrue(model.entityCount >= 3)
        assertTrue(model.geometry.entityTypes.any { it == EntityType.LWPOLYLINE.code })
        assertTrue(model.bounds.width > 0f)
        assertTrue(model.bounds.height > 0f)
    }

    @Test
    fun inchUnits_areConvertedToMm() {
        val model = parse("G20", "G1 X1 Y0")
        assertEquals(1, model.entityCount)
        assertEquals(25.4f, model.bounds.width, 0.01f)
        assertEquals(0f, model.bounds.height, 0.01f)
    }

    @Test
    fun commentsLineNumbersAndGarbage_doNotThrow() {
        val text = buildString {
            appendLine("N10 G21 G90 (块注释开始")
            appendLine("继续注释) G1 X1 Y1 ; 行尾注释")
            appendLine("%")
            appendLine("O1234")
            appendLine("M3 S1000")
            appendLine("G4 P2")
            appendLine("G1 X2 (注释) Y2")
            appendLine("完全是垃圾输入 !!!")
        }
        val model = GcodeParser.parse(text.toByteArray())
        assertNotNull(model)
        assertEquals(2, model.entityCount)
    }
}

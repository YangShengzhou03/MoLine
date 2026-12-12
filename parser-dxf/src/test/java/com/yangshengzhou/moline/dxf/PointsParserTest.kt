package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.EntityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointsParserTest {

    private fun parse(text: String) = PointsParser.parse(text.toByteArray())

    @Test
    fun csvCoordinates_produceSolidMarks() {
        val model = parse("0,0\n10,0\n10,10\n")
        assertEquals(3, model.entityCount)
        assertTrue(model.geometry.entityTypes.all { it == EntityType.SOLID.code })
        assertEquals("PTS", model.stats.format)
        // 点标记方块会略微外扩边界，校验点位范围被完整包含即可
        assertTrue(model.bounds.width >= 10f)
        assertTrue(model.bounds.height >= 10f)
        assertTrue(model.bounds.width < 11f)
        assertTrue(model.bounds.height < 11f)
    }

    @Test
    fun mixedSeparators_areHandled() {
        val model = parse("1 2\n3;4\n5\t6\n7,8\n")
        assertEquals(4, model.entityCount)
    }

    @Test
    fun commentsHeadersAndExtraColumns_areSkipped() {
        val text = buildString {
            appendLine("# 注释行")
            appendLine("; 分号注释")
            appendLine("// 斜杠注释")
            appendLine("X,Y,Z,名称")
            appendLine("1,2,3,点A")
            appendLine("not,a,number")
            appendLine("4,5,6,点B")
        }
        val model = parse(text)
        assertEquals(2, model.entityCount)
        assertTrue(model.bounds.width >= 3f)
        assertTrue(model.bounds.height >= 3f)
    }

    @Test
    fun scientificNotationAndSigns_areParsed() {
        val model = parse("-1.5e2,2.5E-1\n+3,4\n")
        assertEquals(2, model.entityCount)
        assertTrue(model.bounds.width >= 153f)
        assertTrue(model.bounds.height >= 3.75f)
    }

    @Test
    fun emptyInput_produceNoEntities() {
        val model = parse("")
        assertEquals(0, model.entityCount)
        assertEquals("PTS", model.stats.format)
    }
}

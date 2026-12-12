package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BomExtractorTest {

    private fun model(vararg inserts: InsertRecord): DrawingModel {
        val geo = GeometryModel(
            FloatArray(0), IntArray(0), IntArray(0), IntArray(0),
            IntArray(0), IntArray(0), FloatArray(0), emptyList(),
        )
        return DrawingModel(
            geo, emptyList(), emptyMap(), inserts.toList(), BoundingBox(0f, 0f, 1f, 1f),
            skippedCount = 0, stats = ParseStats("DXF", 0L, 0, 0),
        )
    }

    private fun insert(
        index: Int,
        block: String,
        vararg attribs: Attrib,
    ) = InsertRecord(
        entityIndex = index,
        blockName = block,
        x = 0f, y = 0f, scaleX = 1f, scaleY = 1f, rotation = 0f,
        attribs = attribs.toList(),
    )

    @Test
    fun `groups by block name and collects tag values`() {
        val m = model(
            insert(0, "门", Attrib("名称", "双开门"), Attrib("宽度", "2400")),
            insert(1, "门", Attrib("名称", "单开门"), Attrib("宽度", "900")),
            insert(2, "窗", Attrib("名称", "推拉窗")),
            insert(3, "无属性块"),
        )
        val groups = BomExtractor.extract(m)
        assertEquals(2, groups.size)

        val door = groups[0]
        assertEquals("门", door.blockName)
        assertEquals(2, door.count)
        assertEquals(listOf("名称", "宽度"), door.tags.map { it.first })
        assertEquals(listOf("双开门", "单开门"), door.tags[0].second)
        assertEquals(listOf("2400", "900"), door.tags[1].second)

        val win = groups[1]
        assertEquals("窗", win.blockName)
        assertEquals(1, win.count)
    }

    @Test
    fun `csv has one row per instance with unioned tags`() {
        val m = model(
            insert(0, "门", Attrib("名称", "双开门"), Attrib("宽度", "2400")),
            insert(1, "门", Attrib("名称", "单开门"), Attrib("宽度", "900")),
            insert(2, "窗", Attrib("名称", "推拉窗")),
        )
        val lines = BomExtractor.toCsv(m).trimEnd('\n').lines()
        assertEquals("Block,名称,宽度", lines[0])
        assertEquals("门,双开门,2400", lines[1])
        assertEquals("门,单开门,900", lines[2])
        assertEquals("窗,推拉窗,", lines[3])
        assertEquals(4, lines.size)
    }

    @Test
    fun `csv escapes commas and quotes`() {
        val m = model(insert(0, "块,甲", Attrib("名", "含\"引号\"")))
        val line = BomExtractor.toCsv(m).lines()[1]
        assertTrue(line.startsWith("\"块,甲\""))
        assertTrue(line.contains("\"含\"\"引号\"\"\""))
    }

    @Test
    fun `empty when no attribs`() {
        val m = model(insert(0, "空块"))
        assertTrue(BomExtractor.extract(m).isEmpty())
        assertEquals("", BomExtractor.toCsv(m))
    }
}

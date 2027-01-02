package com.yangshengzhou.moline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShxFontTest {

    /** 构造 SHAPES 字体：code 0 为信息块，code 65 为一个简单折线。 */
    private fun shapesBytes(): ByteArray {
        val info = byteArrayOf(
            *"TestFont".toByteArray(Charsets.US_ASCII), 0, 8.toByte(), 2.toByte(), 0,
        )
        // 落笔 → (10,0) → (10,5) → 抬笔 → 前进到 (22,0) → 结束
        val glyph = byteArrayOf(
            *"A".toByteArray(Charsets.US_ASCII), 0,
            1, 8, 10, 0,
            8, 0, 5,
            2,
            8, 12, 0,
            0, 0,
        )
        val out = ArrayList<Byte>()
        out.addAll("AutoCAD-86 shapes 1.0".toByteArray(Charsets.US_ASCII).toList())
        out.add(13); out.add(10); out.add(26)
        fun u16(v: Int) { out.add((v shr 8).toByte()); out.add((v and 0xFF).toByte()) }
        u16(0); u16(65); u16(2)          // 首形号 / 末形号 / 形数
        u16(0); u16(info.size)           // 索引：code 0
        u16(65); u16(glyph.size)         // 索引：code 65
        info.forEach { out.add(it) }
        glyph.forEach { out.add(it) }
        return out.toByteArray()
    }

    private fun bigFontBytes(code: Int = 65, glyph: ByteArray = byteArrayOf(1, 8, 10, 0, 0)): ByteArray {
        val out = ArrayList<Byte>()
        out.addAll("AutoCAD-86 bigfont 1.0".toByteArray(Charsets.US_ASCII).toList())
        out.add(13); out.add(10); out.add(26)
        fun u16(v: Int) { out.add((v shr 8).toByte()); out.add((v and 0xFF).toByte()) }
        fun u32(v: Long) {
            out.add(((v shr 24) and 0xFF).toByte()); out.add(((v shr 16) and 0xFF).toByte())
            out.add(((v shr 8) and 0xFF).toByte()); out.add((v and 0xFF).toByte())
        }
        u16(0)                            // 保留
        u16(1)                            // 字符数
        u16(0)                            // 偏移表长度
        val offset = 39
        u16(code); u16(glyph.size); u32(offset.toLong())
        glyph.forEach { out.add(it) }
        return out.toByteArray()
    }

    /** 多字形 bigfont，用于验证子形（命令 7）的字节偏移。 */
    private fun bigFontMultiBytes(vararg glyphs: Pair<Int, ByteArray>): ByteArray {
        val out = ArrayList<Byte>()
        out.addAll("AutoCAD-86 bigfont 1.0".toByteArray(Charsets.US_ASCII).toList())
        out.add(13); out.add(10); out.add(26)
        fun u16(v: Int) { out.add((v shr 8).toByte()); out.add((v and 0xFF).toByte()) }
        fun u32(v: Long) {
            out.add(((v shr 24) and 0xFF).toByte()); out.add(((v shr 16) and 0xFF).toByte())
            out.add(((v shr 8) and 0xFF).toByte()); out.add((v and 0xFF).toByte())
        }
        u16(0)                            // 保留
        u16(glyphs.size)
        u16(0)                            // 偏移表长度
        var offset = 31 + 8 * glyphs.size
        for ((code, glyph) in glyphs) {
            u16(code); u16(glyph.size); u32(offset.toLong())
            offset += glyph.size
        }
        for ((_, glyph) in glyphs) glyph.forEach { out.add(it) }
        return out.toByteArray()
    }

    @Test
    fun parsesShapesHeaderAndGlyph() {
        val font = ShxFont.parse(shapesBytes())
        assertNotNull(font)
        assertEquals("shapes", font!!.fontType)
        assertEquals("TestFont", font.info)
        assertEquals(8, font.baseUp)
        assertEquals(2, font.baseDown)
        assertEquals(10, font.height)
        assertTrue(font.hasChar(65))
        assertFalse(font.hasChar(66))

        val g = font.glyph(65, 20f)
        assertNotNull(g)
        assertEquals(1, g!!.strokes.size)
        val poly = g.strokes[0]
        assertEquals(6, poly.size)
        assertEquals(0f, poly[0], 1e-4f)
        assertEquals(0f, poly[1], 1e-4f)
        assertEquals(25f, poly[2], 1e-4f)   // 10 * 20/8（baseUp=8 为 cap line）
        assertEquals(0f, poly[3], 1e-4f)
        assertEquals(25f, poly[4], 1e-4f)   // 10 * 2.5
        assertEquals(12.5f, poly[5], 1e-4f) // 5 * 2.5
        assertEquals(55f, g.advance, 1e-4f) // 22 * 2.5
        assertEquals(25f, g.maxX, 1e-4f)
        assertEquals(12.5f, g.maxY, 1e-4f)
    }

    @Test
    fun measuresRunByAdvance() {
        val font = ShxFont.parse(shapesBytes())!!
        val run = font.measure("AA", 10f)
        assertNotNull(run)
        assertEquals(2, run!!.glyphs.size)
        assertEquals(55f, run.advance, 1e-4f)   // 2 × 22 × 10/8
        assertEquals(27.5f, run.glyphs[1].minX, 1e-4f)
    }

    @Test
    fun parsesBigFont() {
        val font = ShxFont.parse(bigFontBytes())
        assertNotNull(font)
        assertEquals("bigfont", font!!.fontType)
        val g = font.glyph(65, 10f)
        assertNotNull(g)
        assertEquals(1, g!!.strokes.size)
        assertEquals(12.5f, g.maxX, 1e-4f)
        assertEquals(12.5f, g.advance, 1e-4f)
    }

    @Test
    fun parsesBigFontSubshapeWithOffsets() {
        val subCode = 0x0102
        val parentCode = 0x0103
        // 子形：落笔 → (10,0) → 结束
        val sub = byteArrayOf(1, 8, 10, 0, 0)
        // 父形：落笔 → 子形(0x0102, dx=5, dy=7, w=100) → 结束
        val parent = byteArrayOf(
            1, 7, 0, (subCode shr 8).toByte(), (subCode and 0xFF).toByte(), 5, 7, 100, 0,
        )
        val font = ShxFont.parse(bigFontMultiBytes(parentCode to parent, subCode to sub))!!
        val subGlyph = font.glyph(subCode, 100f)!!
        val parentGlyph = font.glyph(parentCode, 100f)!!
        assertEquals(1, parentGlyph.strokes.size)
        val f = subGlyph.maxX / 10f
        assertEquals(5f * f, parentGlyph.minX, 1e-4f)
        assertEquals(15f * f, parentGlyph.maxX, 1e-4f)
        assertEquals(7f * f, parentGlyph.minY, 1e-4f)
    }

    @Test
    fun bigFontSubshapeTwoSetsAdvance() {
        // bigfont 规范：子形 2 用于定义字宽推进量
        val sub = byteArrayOf(1, 8, 10, 0, 0)
        val parent = byteArrayOf(1, 7, 0, 0, 2, 0, 0, 100, 0)
        val font = ShxFont.parse(bigFontMultiBytes(0x0103 to parent, 2 to sub))!!
        val glyph = font.glyph(0x0103, 100f)!!
        assertEquals(1, glyph.strokes.size)
        assertEquals(glyph.maxX, glyph.advance, 1e-4f)
    }

    @Test
    fun skipsSubshapeAfterVerticalFlag() {
        // 命令 14（竖排标记）后跟子形命令 7；非扩展 bigfont 下该子形占 7 字节
        val glyph = byteArrayOf(
            1, 14, 7, 0, 0, 2, 5, 7, 100,
            8, 0, 5,
            0,
        )
        val font = ShxFont.parse(bigFontBytes(65, glyph))!!
        val g = font.glyph(65, 10f)!!
        assertEquals(1, g.strokes.size)
        val poly = g.strokes[0]
        assertEquals(4, poly.size)
        assertEquals(0f, poly[0], 1e-4f)
        assertEquals(0f, poly[1], 1e-4f)
        // 8,0,5 → (0, 5 * 10/8)
        assertEquals(0f, poly[2], 1e-4f)
        assertEquals(6.25f, poly[3], 1e-4f)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(ShxFont.parse(ByteArray(4)))
        assertNull(ShxFont.parse("not a font file at all".toByteArray()))
    }

    @Test
    fun resolvesCjkFromBigFontAndAppliesWidthFactor() {
        val main = ShxFont.parse(shapesBytes())!!
        val cjkCode = ShxFont.gbkCode('中')
        assertNotNull(cjkCode)
        // 汉字字形：10x10 折线，步进 100
        val cjkGlyph = byteArrayOf(1, 8, 10, 0, 8, 0, 10, 2, 8, 90, 0, 0, 0)
        val big = ShxFont.parse(bigFontBytes(cjkCode!!, cjkGlyph))!!
        assertTrue(big.hasChar(cjkCode))

        val run = main.measure("中A", 10f, big, 1f)
        assertNotNull(run)
        assertEquals(2, run!!.glyphs.size)
        // 汉字：u = 10*0.9/10 = 0.9；西文：u = 10/8 = 1.25
        assertEquals(9f, run.glyphs[0].maxX, 1e-4f)
        assertEquals(90f, run.glyphs[1].minX, 1e-4f)
        assertEquals(90f + 22f * 1.25f, run.advance, 1e-4f)

        // 字宽因子只横向拉伸，纵向不变
        val wide = main.measure("A", 10f, null, 2f)
        assertNotNull(wide)
        assertEquals(25f, wide!!.glyphs[0].maxX, 1e-4f)
        assertEquals(55f, wide.advance, 1e-4f)
    }
}

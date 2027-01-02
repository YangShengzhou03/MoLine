package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.BlockExpander
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.isTrueColor
import com.yangshengzhou.moline.core.trueColorRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DxfParserTest {
    @Test
    fun parsesLinetypeTableAndEntityBinding() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("TABLES")
            appendLine("0"); appendLine("LTYPE")
            appendLine("2"); appendLine("DASHED")
            appendLine("70"); appendLine("2")
            appendLine("49"); appendLine("3.0")
            appendLine("49"); appendLine("-1.5")
            appendLine("0"); appendLine("LAYER")
            appendLine("2"); appendLine("中心线")
            appendLine("62"); appendLine("1")
            appendLine("6"); appendLine("DASHED")
            appendLine("0"); appendLine("ENDTAB")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            // 实体显式引用 DASHED（组码 6）
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("6"); appendLine("DASHED")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("50.0")
            appendLine("21"); appendLine("0.0")
            // 实体无组码 6：继承图层「中心线」的 DASHED
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("中心线")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("5.0")
            appendLine("11"); appendLine("50.0")
            appendLine("21"); appendLine("5.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 线型表：0=实线占位，1=DASHED(3, -1.5)
        assertEquals(2, model.linetypes.size)
        assertEquals(3f, model.linetypes[1][0], 0.001f)
        assertEquals(-1.5f, model.linetypes[1][1], 0.001f)
        assertEquals(1, model.geometry.linetypeOf(0)) // 实体显式引用
        assertEquals(1, model.geometry.linetypeOf(1)) // 图层继承
    }

    @Test
    fun parsesStyleTableAndTextBinding() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("TABLES")
            appendLine("0"); appendLine("STYLE")
            appendLine("2"); appendLine("ROMANS")
            appendLine("3"); appendLine("romans.shx")
            appendLine("50"); appendLine("15.0")
            appendLine("41"); appendLine("0.8")
            appendLine("0"); appendLine("ENDTAB")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("TEXT")
            appendLine("8"); appendLine("0")
            appendLine("7"); appendLine("ROMANS")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("40"); appendLine("5.0")
            appendLine("1"); appendLine("标注")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.geometry.textEntities.size)
        val text = model.geometry.textEntities[0]
        // romans → 衬线提示；15° 倾斜 → skew = -tan(15°)；实体未给 41 → 继承样式 0.8
        assertEquals(1, text.fontHint)
        assertEquals(-Math.tan(Math.toRadians(15.0)).toFloat(), text.obliqueSkew, 0.001f)
        assertEquals(0.8f, text.widthFactor, 0.001f)
        assertEquals("romans.shx", text.fontFile)
    }

    @Test
    fun parsesLineAndEntityCount() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("100.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(4, model.geometry.vertices.size)
        assertEquals(0f, model.geometry.vertices[0])
        assertEquals(100f, model.geometry.vertices[2])
        assertTrue(model.bounds.maxX >= 100f)
    }

    @Test
    fun parsesInsertWithTransformAndBlock() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("BLOCKS")
            appendLine("0"); appendLine("BLOCK")
            appendLine("2"); appendLine("WIN")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("1.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDBLK")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("INSERT")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("WIN")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("50.0")
            appendLine("41"); appendLine("2.0")
            appendLine("42"); appendLine("3.0")
            appendLine("50"); appendLine("90.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(1, model.inserts.size)
        val ins = model.inserts[0]
        assertEquals("WIN", ins.blockName)
        assertEquals(100f, ins.x, 0.001f)
        assertEquals(50f, ins.y, 0.001f)
        assertEquals(2f, ins.scaleX, 0.001f)
        assertEquals(3f, ins.scaleY, 0.001f)
        assertEquals(90f, ins.rotation, 0.001f)
        assertEquals(1, model.blocks.size)
        assertEquals(1, model.blocks["WIN"]?.model?.entityCount)
    }

    @Test
    fun unknownEntity_isSkippedNotFatal() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("5.0")
            appendLine("21"); appendLine("5.0")
            appendLine("0"); appendLine("HATCH")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(1, model.skippedCount)
    }

    @Test
    fun parsesCrlfLineEndings() {
        // LibreDWG 的 DXF 输出为 CRLF，值不应带尾部 \r
        val dxf = buildString {
            append("0\r\nSECTION\r\n")
            append("2\r\nENTITIES\r\n")
            append("0\r\nTEXT\r\n")
            append("8\r\n墙体\r\n")
            append("1\r\n中文标注\r\n")
            append("10\r\n0.0\r\n")
            append("20\r\n0.0\r\n")
            append("40\r\n2.5\r\n")
            append("0\r\nENDSEC\r\n")
            append("0\r\nEOF\r\n")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals("墙体", model.layers[0].name)
        assertEquals("中文标注", model.geometry.textEntities[0].content)
    }

    @Test
    fun parsesLegacyPolylineWithVerticesAndClosure() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("POLYLINE")
            appendLine("8"); appendLine("0")
            appendLine("70"); appendLine("1") // 闭合
            appendLine("10"); appendLine("0.0") // 头部占位组码，应被丢弃
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("VERTEX")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("VERTEX")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("VERTEX")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("100.0")
            appendLine("0"); appendLine("SEQEND")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.POLYLINE.code, model.geometry.entityTypes[0])
        // 3 个顶点 + 闭合回补首点 = 4 点
        assertEquals(4, model.geometry.entityCounts[0])
        assertEquals(8, model.geometry.vertices.size)
        assertEquals(0f, model.geometry.vertices[6])
        assertEquals(0f, model.geometry.vertices[7])
    }

    @Test
    fun parsesEllipsePerimeter() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("ELLIPSE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("100.0")
            appendLine("21"); appendLine("0.0")
            appendLine("40"); appendLine("0.5")
            appendLine("41"); appendLine("0.0")
            appendLine("42"); appendLine("6.283185307")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.ELLIPSE.code, model.geometry.entityTypes[0])
        // 整圆按 64 段拍平（采样密度跟随张角）
        assertEquals(64, model.geometry.entityCounts[0])
        assertEquals(100f, model.bounds.maxX, 1f)
        assertEquals(50f, model.bounds.maxY, 1f)
    }

    @Test
    fun parsesSolidQuad() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("SOLID")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("10.0")
            appendLine("21"); appendLine("0.0")
            appendLine("12"); appendLine("10.0")
            appendLine("22"); appendLine("10.0")
            appendLine("13"); appendLine("0.0")
            appendLine("23"); appendLine("10.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.SOLID.code, model.geometry.entityTypes[0])
        // p1,p2,p4,p3 + 回补 p1 = 5 点
        assertEquals(5, model.geometry.entityCounts[0])
    }

    @Test
    fun parsesDimensionAsAnonymousBlockInsert() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("BLOCKS")
            appendLine("0"); appendLine("BLOCK")
            appendLine("2"); appendLine("*D1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("5.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDBLK")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("DIMENSION")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("*D1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(1, model.inserts.size)
        assertEquals("*D1", model.inserts[0].blockName)
        assertEquals(1, model.blocks["*D1"]?.model?.entityCount)
    }

    @Test
    fun parsesMtextMultichunkAndStripsInlineFormat() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("MTEXT")
            appendLine("8"); appendLine("0")
            appendLine("3"); appendLine("第一段")
            appendLine("1"); appendLine("\\P{\\fSimSun;第二段}")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("40"); appendLine("2.5")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.MTEXT.code, model.geometry.entityTypes[0])
        assertEquals("第一段\n第二段", model.geometry.textEntities[0].content)
    }

    @Test
    fun parsesLwpolylineBulgeAsArc() {
        // (0,0)→(1,0) 凸度 1 = 半圆，圆心 (0.5,0)，逆时针经过 (0.5,-0.5)
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LWPOLYLINE")
            appendLine("8"); appendLine("0")
            appendLine("90"); appendLine("2")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("42"); appendLine("1.0")
            appendLine("10"); appendLine("1.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        // 首末顶点保留，中间为弧采样点：半圆 75 段内点 + 2 端点
        assertEquals(76, model.geometry.entityCounts[0])
        assertEquals(0f, model.geometry.vertices[0], 1e-4f)
        assertEquals(1f, model.geometry.vertices[75 * 2], 1e-4f)
        // 弧最低点应明显低于弦
        assertTrue(model.bounds.minY < -0.45f)
    }

    @Test
    fun parsesLwpolylineClosedFlag() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LWPOLYLINE")
            appendLine("8"); appendLine("0")
            appendLine("90"); appendLine("3")
            appendLine("70"); appendLine("1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("10.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        // 3 顶点 + 回补首点 = 4 点
        assertEquals(4, model.geometry.entityCounts[0])
        assertEquals(0f, model.geometry.vertices[6], 1e-4f)
        assertEquals(0f, model.geometry.vertices[7], 1e-4f)
    }

    @Test
    fun skipsPaperspaceEntities() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("67"); appendLine("1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("5.0")
            appendLine("21"); appendLine("5.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(0, model.entityCount)
    }

    @Test
    fun usesTablesLayerColorNotEntityColor() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("TABLES")
            appendLine("0"); appendLine("LAYER")
            appendLine("2"); appendLine("墙体")
            appendLine("62"); appendLine("5")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("墙体")
            appendLine("62"); appendLine("1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("5.0")
            appendLine("21"); appendLine("5.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        // 图层色取 TABLES 的 62=5，实体自身 62=1 只记在实体上
        assertEquals(5, model.layers[0].colorIndex)
        assertEquals(1, model.geometry.colorIndices[0])
    }

    @Test
    fun parsesTrueColorGroup420() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("62"); appendLine("1")
            appendLine("420"); appendLine("16711680")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("5.0")
            appendLine("21"); appendLine("5.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        val c = model.geometry.colorIndices[0]
        assertTrue(isTrueColor(c))
        assertEquals(0xFF0000, trueColorRgb(c))
    }

    @Test
    fun parsesLeaderAsPolyline() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LEADER")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("5.0")
            appendLine("20"); appendLine("5.0")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("5.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 引线折线 + 尖端箭头
        assertEquals(2, model.entityCount)
        assertEquals(EntityType.LWPOLYLINE.code, model.geometry.entityTypes[0])
        assertEquals(3, model.geometry.entityCounts[0])
        assertEquals(EntityType.SOLID.code, model.geometry.entityTypes[1])
        assertEquals(10f, model.bounds.maxX, 1e-4f)
    }

    @Test
    fun insertPlaceholderDoesNotPolluteBounds() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("100.0")
            appendLine("11"); appendLine("200.0")
            appendLine("21"); appendLine("200.0")
            appendLine("0"); appendLine("DIMENSION")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("*D99")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(2, model.entityCount)
        // DIMENSION 占位 (0,0) 不应把边界拉到原点
        assertEquals(100f, model.bounds.minX, 1e-4f)
        assertEquals(100f, model.bounds.minY, 1e-4f)
    }

    @Test
    fun expandsMinserGridInsert() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("BLOCKS")
            appendLine("0"); appendLine("BLOCK")
            appendLine("2"); appendLine("WIN")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("1.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDBLK")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("INSERT")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("WIN")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("100.0")
            appendLine("70"); appendLine("2")
            appendLine("71"); appendLine("2")
            appendLine("44"); appendLine("10.0")
            appendLine("45"); appendLine("20.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.inserts.size)
        assertEquals(2, model.inserts[0].rows)
        assertEquals(2, model.inserts[0].cols)
        // 2 行 × 2 列展开为 4 个实体，列距 10 沿 X、行距 20 沿 Y（DXF 组码 44/45 语义）
        val expanded = BlockExpander.expand(model)
        assertEquals(4, expanded.entityCount)
        val xs = mutableListOf<Float>()
        val ys = mutableListOf<Float>()
        for (e in 0 until expanded.entityCount) {
            val off = expanded.geometry.entityOffsets[e]
            xs.add(expanded.geometry.vertices[off])
            ys.add(expanded.geometry.vertices[off + 1])
        }
        assertTrue(xs.contains(100f)); assertTrue(xs.contains(110f))
        assertTrue(ys.contains(100f)); assertTrue(ys.contains(120f))
    }

    @Test
    fun mirrorsNegativeExtrusion() {
        // 法向 (0,0,-1)：OCS→WCS 镜像 X
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("10.0")
            appendLine("21"); appendLine("0.0")
            appendLine("210"); appendLine("0.0")
            appendLine("220"); appendLine("0.0")
            appendLine("230"); appendLine("-1.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(0f, model.geometry.vertices[0], 1e-4f)
        assertEquals(-10f, model.geometry.vertices[2], 1e-4f)
    }

    @Test
    fun parsesHatchPolylinePathOutline() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("HATCH")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("SOLID")
            appendLine("70"); appendLine("1")
            appendLine("91"); appendLine("1")
            appendLine("92"); appendLine("2")
            appendLine("72"); appendLine("0")
            appendLine("73"); appendLine("1")
            appendLine("93"); appendLine("3")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("10.0")
            appendLine("97"); appendLine("0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 单个 HATCH 实体承载边界环
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.HATCH.code, model.geometry.entityTypes[0])
        val hatch = model.geometry.hatchLoops.single()
        assertEquals(1, hatch.loops.size)
        // 3 顶点 + 闭合回补 = 4 点
        assertEquals(4, hatch.loops[0].size / 2)
    }

    @Test
    fun fillsClosedEdgePathAsSolid() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("HATCH")
            appendLine("8"); appendLine("0")
            appendLine("91"); appendLine("1")
            appendLine("92"); appendLine("0")
            appendLine("93"); appendLine("3")
            appendLine("72"); appendLine("1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("10.0")
            appendLine("21"); appendLine("0.0")
            appendLine("72"); appendLine("1")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("10.0")
            appendLine("21"); appendLine("10.0")
            appendLine("72"); appendLine("1")
            appendLine("10"); appendLine("10.0")
            appendLine("20"); appendLine("10.0")
            appendLine("11"); appendLine("0.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 3 条直线边拼成 1 个 HATCH 填充环
        assertEquals(1, model.geometry.entityTypes.count { it == EntityType.HATCH.code })
        val loops = model.geometry.hatchLoops.single().loops
        assertEquals(1, loops.size)
        // 3 条边去重连接点后 4 点（末点回到起点）
        assertEquals(4, loops[0].size / 2)
    }

    @Test
    fun fillsClosedPathWithRepeatedFirstVertex() {
        // 闭合环同时重复首点（部分导出器会这样写）：去重后仍应填充
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("HATCH")
            appendLine("8"); appendLine("0")
            appendLine("91"); appendLine("1")
            appendLine("92"); appendLine("2")
            appendLine("72"); appendLine("1")
            appendLine("73"); appendLine("1")
            appendLine("93"); appendLine("4")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("80.0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 重复首点去重后仍登记为 HATCH 填充环
        assertEquals(1, model.geometry.entityTypes.count { it == EntityType.HATCH.code })
        assertEquals(1, model.geometry.hatchLoops.single().loops.size)
    }

    @Test
    fun parsesHatchArcEdgeOutline() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("HATCH")
            appendLine("8"); appendLine("0")
            appendLine("91"); appendLine("1")
            appendLine("92"); appendLine("0")
            appendLine("93"); appendLine("1")
            appendLine("72"); appendLine("2")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("40"); appendLine("5.0")
            appendLine("50"); appendLine("0.0")
            appendLine("51"); appendLine("90.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        // 0°→90° 圆弧拍平：(5,0) 到 (0,5)
        assertEquals(5f, model.bounds.maxX, 0.05f)
        assertEquals(5f, model.bounds.maxY, 0.05f)
    }

    @Test
    fun clipsXlineToBoundsWithoutPolluting() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("100.0")
            appendLine("11"); appendLine("200.0")
            appendLine("21"); appendLine("200.0")
            appendLine("0"); appendLine("XLINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("150.0")
            appendLine("20"); appendLine("150.0")
            appendLine("11"); appendLine("1.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(2, model.entityCount)
        // 无限线被裁剪进外扩边界盒，且不污染 fit 边界
        assertEquals(100f, model.bounds.minX, 1e-4f)
        assertEquals(200f, model.bounds.maxX, 1e-4f)
        val off = model.geometry.entityOffsets[1]
        val x1 = model.geometry.vertices[off]
        val x2 = model.geometry.vertices[off + 2]
        assertTrue(x1 in 89f..211f)
        assertTrue(x2 in 89f..211f)
        assertTrue(x1 < x2)
    }

    @Test
    fun splineEvaluatesRealCurveNotControlPolygon() {
        // 三次 B 样条（Clamped）：控制点 (0,0)(1,2)(2,-2)(3,0)，节点 [0,0,0,0,1,1,1,1]
        // 控制点多边形在 t=0.5 处会经过 (2,-2) 附近；真曲线不应穿过控制点凹陷
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("SPLINE")
            appendLine("8"); appendLine("0")
            appendLine("70"); appendLine("8")
            appendLine("71"); appendLine("3")
            appendLine("72"); appendLine("8")
            appendLine("73"); appendLine("4")
            appendLine("12"); appendLine("0.0")
            appendLine("22"); appendLine("0.0")
            appendLine("40"); appendLine("0.0")
            appendLine("40"); appendLine("0.0")
            appendLine("40"); appendLine("0.0")
            appendLine("40"); appendLine("0.0")
            appendLine("40"); appendLine("1.0")
            appendLine("40"); appendLine("1.0")
            appendLine("40"); appendLine("1.0")
            appendLine("40"); appendLine("1.0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("1.0")
            appendLine("20"); appendLine("2.0")
            appendLine("10"); appendLine("2.0")
            appendLine("20"); appendLine("-2.0")
            appendLine("10"); appendLine("3.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        assertEquals(EntityType.SPLINE.code, model.geometry.entityTypes[0])
        // 曲线端点 = 首末控制点（Clamped 性质）
        val n = model.geometry.entityCounts[0]
        val off = model.geometry.entityOffsets[0]
        val v = model.geometry.vertices
        assertEquals(0f, v[off], 1e-4f)
        assertEquals(0f, v[off + 1], 1e-4f)
        assertEquals(3f, v[off + (n - 1) * 2], 1e-4f)
        assertEquals(0f, v[off + (n - 1) * 2 + 1], 1e-4f)
        // t=0.5 的真曲线值 ≈ (1.5, 0)；控制点多边形则偏离（凹向 -2）
        val midIdx = n / 2
        val midX = v[off + midIdx * 2]
        val midY = v[off + midIdx * 2 + 1]
        assertEquals(1.5f, midX, 0.1f)
        assertTrue(midY > -0.6f)
    }

    @Test
    fun splineMissingKnotsFallsBackToControlPolygon() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("SPLINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("10"); appendLine("5.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.entityCount)
        // 无节点矢量：退化为控制点折线（2 点直线）
        assertEquals(2, model.geometry.entityCounts[0])
    }

    @Test
    fun parsesMleaderLineDoglegAndText() {
        // libredwg DXF 输出结构：CONTEXT_DATA{ 文本 + LEADER{ LEADER_LINE{ 顶点 } } }
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("MULTILEADER")
            appendLine("8"); appendLine("0")
            appendLine("300"); appendLine("CONTEXT_DATA{")
            appendLine("40"); appendLine("1.0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("30"); appendLine("0.0")
            appendLine("41"); appendLine("2.5")
            appendLine("290"); appendLine("1")
            appendLine("304"); appendLine("检查 M10")
            appendLine("12"); appendLine("10.0")
            appendLine("22"); appendLine("10.0")
            appendLine("32"); appendLine("0.0")
            appendLine("302"); appendLine("LEADER{")
            appendLine("290"); appendLine("1")
            appendLine("291"); appendLine("1")
            appendLine("10"); appendLine("5.0")
            appendLine("20"); appendLine("5.0")
            appendLine("30"); appendLine("0.0")
            appendLine("11"); appendLine("1.0")
            appendLine("21"); appendLine("0.0")
            appendLine("31"); appendLine("0.0")
            appendLine("40"); appendLine("3.0")
            appendLine("304"); appendLine("LEADER_LINE{")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("30"); appendLine("0.0")
            appendLine("10"); appendLine("5.0")
            appendLine("20"); appendLine("5.0")
            appendLine("30"); appendLine("0.0")
            appendLine("305"); appendLine("}")
            appendLine("305"); appendLine("}")
            appendLine("303"); appendLine("}")
            appendLine("301"); appendLine("}")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 引线折线 + 箭头 + 狗腿基线 + 注释文字
        assertEquals(4, model.entityCount)
        assertEquals(EntityType.LWPOLYLINE.code, model.geometry.entityTypes[0])
        assertEquals(EntityType.SOLID.code, model.geometry.entityTypes[1])
        assertEquals(EntityType.LINE.code, model.geometry.entityTypes[2])
        // 狗腿：末点 (5,5) 沿 (1,0) 延伸 3 → (8,5)
        val off = model.geometry.entityOffsets[2]
        assertEquals(5f, model.geometry.vertices[off], 1e-4f)
        assertEquals(8f, model.geometry.vertices[off + 2], 1e-4f)
        val text = model.geometry.textEntities.single()
        assertEquals("检查 M10", text.content)
        assertEquals(2.5f, text.height, 1e-4f)
        assertEquals(10f, text.insertX, 1e-4f)
        assertEquals(10f, text.insertY, 1e-4f)
    }

    @Test
    fun parsesInsertAttribsForBom() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("INSERT")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("门")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("ATTRIB")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("名称")
            appendLine("1"); appendLine("双开门")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("40"); appendLine("5.0")
            appendLine("0"); appendLine("ATTRIB")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("宽度")
            appendLine("1"); appendLine("2400")
            appendLine("0"); appendLine("SEQEND")
            appendLine("8"); appendLine("0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.inserts.size)
        val attribs = model.inserts[0].attribs
        assertEquals(2, attribs.size)
        assertEquals("名称" to "双开门", attribs[0].tag to attribs[0].value)
        assertEquals("宽度" to "2400", attribs[1].tag to attribs[1].value)
        assertEquals(5f, attribs[0].height, 1e-4f)
    }

    @Test
    fun rendersOleImageWipeoutAsPlaceholderRectAndLabel() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            // OLE2FRAME：10/20 左上 (100,200)，11/21 右下 (300,100)
            appendLine("0"); appendLine("OLE2FRAME")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("200.0")
            appendLine("11"); appendLine("300.0")
            appendLine("21"); appendLine("100.0")
            // IMAGE：插入点 + U/V 矢量张成 100×50 矩形
            appendLine("0"); appendLine("IMAGE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("100.0")
            appendLine("21"); appendLine("0.0")
            appendLine("12"); appendLine("0.0")
            appendLine("22"); appendLine("50.0")
            // WIPEOUT：同上
            appendLine("0"); appendLine("WIPEOUT")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("500.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("60.0")
            appendLine("21"); appendLine("0.0")
            appendLine("12"); appendLine("0.0")
            appendLine("22"); appendLine("40.0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        // 每个对象 = 1 个闭合占位矩形 + 1 条说明文字
        assertEquals(6, model.entityCount)
        var rects = 0
        for (e in 0 until model.entityCount) {
            if (model.geometry.typeOf(e) == EntityType.LWPOLYLINE) {
                rects++
                assertEquals(5, model.geometry.entityCounts[e])
            }
        }
        assertEquals(3, rects)
        assertEquals(3, model.geometry.textEntities.size)
        assertTrue(model.geometry.textEntities.all { it.content.contains("暂不支持显示") })
        // IMAGE 位于原点，占位框外接盒即整体边界
        assertEquals(0f, model.bounds.minX, 1e-3f)
        assertEquals(0f, model.bounds.minY, 1e-3f)
        assertEquals(560f, model.bounds.maxX, 1e-3f) // WIPEOUT 500+60=560 为最右
    }

    @Test
    fun parsesAcadTableAsBlockInsertWithAttribs() {
        val dxf = buildString {
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("BLOCKS")
            appendLine("0"); appendLine("BLOCK")
            appendLine("2"); appendLine("*T1")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("0"); appendLine("LINE")
            appendLine("8"); appendLine("0")
            appendLine("10"); appendLine("0.0")
            appendLine("20"); appendLine("0.0")
            appendLine("11"); appendLine("60.0")
            appendLine("21"); appendLine("0.0")
            appendLine("0"); appendLine("ENDBLK")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("SECTION")
            appendLine("2"); appendLine("ENTITIES")
            appendLine("0"); appendLine("ACAD_TABLE")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("*T1")
            appendLine("10"); appendLine("100.0")
            appendLine("20"); appendLine("100.0")
            appendLine("0"); appendLine("ATTRIB")
            appendLine("8"); appendLine("0")
            appendLine("2"); appendLine("序号")
            appendLine("1"); appendLine("1")
            appendLine("0"); appendLine("SEQEND")
            appendLine("8"); appendLine("0")
            appendLine("0"); appendLine("ENDSEC")
            appendLine("0"); appendLine("EOF")
        }
        val model = DxfParser(dxf).parse()
        assertEquals(1, model.inserts.size)
        assertEquals("*T1", model.inserts[0].blockName)
        assertEquals(100f, model.inserts[0].x, 1e-3f)
        assertEquals(1, model.inserts[0].attribs.size)
        assertEquals("序号" to "1", model.inserts[0].attribs[0].tag to model.inserts[0].attribs[0].value)
        val expanded = BlockExpander.expand(model)
        assertEquals(1, expanded.entityCount)
        assertEquals(EntityType.LINE.code, expanded.geometry.entityTypes[0])
    }
}

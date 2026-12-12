package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.BlockExpander
import com.yangshengzhou.moline.core.BoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 离群实体与官方范围（$EXTMIN/$EXTMAX）回归：
 * 工程图常含坐标远离主区的残留实体，顶点包围盒会把主内容压成一个点；
 * 有效边界必须优先采用 HEADER 的官方范围（ADR-040 显示空白修复）。
 */
class ExtBoundsTest {

    /** 主区实体 + 一个远端离群 LINE + $EXTMIN/$EXTMAX 官方范围。 */
    @Test
    fun extBoundsOverrideVertexBounds() {
        val dxf = buildDxf(
            ext = "  9\n\$EXTMIN\n 10\n0.0\n 20\n0.0\n" +
                "  9\n\$EXTMAX\n 10\n100.0\n 20\n80.0\n",
            entities = "  0\nLINE\n  8\n0\n 10\n0.0\n 20\n0.0\n 11\n100.0\n 21\n80.0\n" +
                // 离群实体：x 达 5,000,000
                "  0\nLINE\n  8\n0\n 10\n5000000.0\n 20\n5000000.0\n 11\n5100000.0\n 21\n5100000.0\n",
        )
        val model = DxfParser(dxf).parse()
        assertEquals(BoundingBox(0f, 0f, 100f, 80f), model.bounds)
        assertEquals(BoundingBox(0f, 0f, 100f, 80f), model.extBounds)
    }

    /** INSERT 展开后同样保留官方范围（块内几何不再参与边界计算）。 */
    @Test
    fun expandedInsertKeepsExtBounds() {
        val dxf = buildDxf(
            ext = "  9\n\$EXTMIN\n 10\n0.0\n 20\n0.0\n" +
                "  9\n\$EXTMAX\n 10\n100.0\n 20\n80.0\n",
            entities = "  0\nINSERT\n  8\n0\n  2\nBLK\n 10\n0.0\n 20\n0.0\n" +
                // 离群 LINE 在顶层
                "  0\nLINE\n  8\n0\n 10\n5000000.0\n 20\n5000000.0\n 11\n5100000.0\n 21\n5100000.0\n",
            blocks = "  0\nBLOCK\n  2\nBLK\n 10\n0.0\n 20\n0.0\n" +
                "  0\nLINE\n  8\n0\n 10\n0.0\n 20\n0.0\n 11\n10.0\n 21\n10.0\n" +
                // 块内离群实体
                "  0\nLINE\n  8\n0\n 10\n9000000.0\n 20\n9000000.0\n 11\n9100000.0\n 21\n9100000.0\n" +
                "  0\nENDBLK\n",
        )
        val expanded = BlockExpander.expand(DxfParser(dxf).parse())
        assertEquals(BoundingBox(0f, 0f, 100f, 80f), expanded.bounds)
        assertEquals(3, expanded.entityCount) // 块内 2（含离群）+ 顶层 1
    }

    /** 无官方范围时回退顶点包围盒；声明无效（零面积）时同样回退。 */
    @Test
    fun fallsBackToVertexBoundsWithoutValidExt() {
        val entities = "  0\nLINE\n  8\n0\n 10\n0.0\n 20\n0.0\n 11\n50.0\n 21\n40.0\n"
        val noExt = DxfParser(buildDxf(ext = "", entities = entities)).parse()
        assertEquals(BoundingBox(0f, 0f, 50f, 40f), noExt.bounds)
        assertNull(noExt.extBounds)

        val zeroExt = DxfParser(
            buildDxf(
                ext = "  9\n\$EXTMIN\n 10\n0.0\n 20\n0.0\n  9\n\$EXTMAX\n 10\n0.0\n 20\n0.0\n",
                entities = entities,
            ),
        ).parse()
        assertEquals(BoundingBox(0f, 0f, 50f, 40f), zeroExt.bounds)
        assertNull(zeroExt.extBounds)
    }

    // ---- 构造最小 DXF 文本 ----

    private fun header(ext: String) = (
        "999\nLibreDWG\n" +
            "  0\nSECTION\n  2\nHEADER\n  9\n\$ACADVER\n  1\nAC1018\n" +
            ext +
            "  0\nENDSEC\n"
        )

    private fun layerTable() = (
        "  0\nSECTION\n  2\nTABLES\n" +
            "  0\nLAYER\n  2\n0\n 70\n0\n 62\n7\n" +
            "  0\nENDSEC\n"
        )

    private fun blocksSection(inner: String) = if (inner.isEmpty()) "" else "  0\nSECTION\n  2\nBLOCKS\n$inner  0\nENDSEC\n"

    private fun entitiesSection(inner: String) = "  0\nSECTION\n  2\nENTITIES\n$inner  0\nENDSEC\n  0\nEOF\n"

    private fun buildDxf(ext: String, entities: String, blocks: String = "") =
        header(ext) + layerTable() + blocksSection(blocks) + entitiesSection(entities)
}

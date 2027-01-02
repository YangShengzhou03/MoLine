package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.HatchPattern
import com.yangshengzhou.moline.core.HatchPatternLine
import org.junit.Assert.assertTrue
import org.junit.Test

class HatchPatternTest {

    private fun square(size: Float) = floatArrayOf(0f, 0f, size, 0f, size, size, 0f, size)

    /** 45° 斜线填充一个正方形：每条段都必须落在正方形内，且数量随间距变小而变多。 */
    @Test
    fun linesStayInsideLoop() {
        val loops = listOf(square(100f))
        fun family(spacing: Float) = HatchPattern(
            listOf(
                HatchPatternLine(
                    angle = 45f,
                    originX = 0f,
                    originY = 0f,
                    offsetX = spacing * 0.7071f,
                    offsetY = spacing * 0.7071f,
                    dashes = FloatArray(0),
                ),
            ),
        )
        val coarse = HatchPatterns.segments(loops, family(20f))
        val fine = HatchPatterns.segments(loops, family(5f))
        assertTrue("粗间距应产出线段", coarse.isNotEmpty())
        assertTrue("细间距线段应更多", fine.size > coarse.size)
        var i = 0
        while (i + 3 < fine.size) {
            val xs = floatArrayOf(fine[i], fine[i + 2])
            val ys = floatArrayOf(fine[i + 1], fine[i + 3])
            for (k in 0..1) {
                assertTrue("x 越界 ${xs[k]}", xs[k] >= -0.01f && xs[k] <= 100.01f)
                assertTrue("y 越界 ${ys[k]}", ys[k] >= -0.01f && ys[k] <= 100.01f)
            }
            i += 4
        }
    }

    /** 有孔洞时，落在孔内的部分要被裁掉：总段长应小于同尺寸实心区域。 */
    @Test
    fun holeRemovesSegments() {
        val outer = square(100f)
        val hole = floatArrayOf(40f, 40f, 60f, 40f, 60f, 60f, 40f, 60f)
        val pattern = HatchPattern(
            listOf(HatchPatternLine(0f, 0f, 5f, 0f, 10f, FloatArray(0))),
        )
        val solidLen = totalLength(HatchPatterns.segments(listOf(outer), pattern))
        val holedLen = totalLength(HatchPatterns.segments(listOf(outer, hole), pattern))
        assertTrue("孔洞应减少填充长度", holedLen < solidLen * 0.99f)
        assertTrue("孔洞不应把填充清空", holedLen > solidLen * 0.5f)
    }

    /** 图案自带虚线：段被切碎，端点仍在区域内。 */
    @Test
    fun dashedPatternSplitsSpans() {
        val loops = listOf(square(100f))
        val solid = HatchPattern(listOf(HatchPatternLine(0f, 0f, 5f, 0f, 20f, FloatArray(0))))
        val dashed = HatchPattern(listOf(HatchPatternLine(0f, 0f, 5f, 0f, 20f, floatArrayOf(2f, 2f))))
        assertTrue(
            "虚线应比实线产生更多段",
            HatchPatterns.segments(loops, dashed).size > HatchPatterns.segments(loops, solid).size,
        )
    }

    /** 复现真机数据：90° 竖线、间距向量 (-2.828,0)、闭合方形（首尾点重复）。 */
    @Test
    fun verticalFamilyOnClosedSquare() {
        val loop = floatArrayOf(255f, 200f, 315f, 200f, 315f, 260f, 255f, 260f, 255f, 200f)
        val pattern = HatchPattern(
            listOf(HatchPatternLine(90f, 0f, 0f, -2.828427f, 0f, FloatArray(0))),
        )
        val segments = HatchPatterns.segments(listOf(loop), pattern)
        assertTrue("方形图案填充应有线段，实得 ${segments.size / 4} 段", segments.size >= 8)
        assertTrue("段数不应异常多：${segments.size / 4}", segments.size / 4 < 60)
    }

    private fun totalLength(segments: FloatArray): Float {
        var total = 0f
        var i = 0
        while (i + 3 < segments.size) {
            total += kotlin.math.hypot(
                (segments[i + 2] - segments[i]).toDouble(),
                (segments[i + 3] - segments[i + 1]).toDouble(),
            ).toFloat()
            i += 4
        }
        return total
    }
}

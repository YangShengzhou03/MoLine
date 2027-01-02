package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.HatchPattern
import com.yangshengzhou.moline.core.HatchPatternLine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 图案填充（如 ANSI31 的 45° 斜线）→ 世界坐标线段。
 *
 * 对标 ODA 的 `OdGiHatchPattern` 展开：引擎不做图案贴图，而是把图案线族真正算成线段，
 * 这样线宽 / 颜色 / 虚线都走与普通线段完全相同的管线，缩放时也不会有贴图模糊。
 *
 * 做法：
 * 1. 每条图案线族按 `起点 + k×间距向量` 铺满填充区域包围盒；
 * 2. 用奇偶规则裁剪（把全部环的边一起求交、排序、成对取内部区间），
 *    外环减孔洞天然正确，也不要求环的方向一致；
 * 3. 图案自带虚线节奏时按段长切分。
 */
object HatchPatterns {

    /** 单族图案线最多展开的条数，防止畸形图案把一张图拖死。 */
    private const val MAX_LINES_PER_FAMILY = 4000

    /** 线段端点数组形式 `[x0,y0,x1,y1, ...]`（世界坐标）；无可见段时返回空数组。 */
    fun segments(loops: List<FloatArray>, pattern: HatchPattern): FloatArray {
        if (loops.isEmpty() || pattern.lines.isEmpty()) return FloatArray(0)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (loop in loops) {
            var i = 0
            while (i + 1 < loop.size) {
                val x = loop[i]
                val y = loop[i + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += 2
            }
        }
        if (!(maxX > minX) || !(maxY > minY)) return FloatArray(0)

        val out = FloatBag(256)
        // 复用缓冲区：交点参数与配对结果
        val hits = DoubleBag(32)
        val spans = DoubleBag(16)
        for (family in pattern.lines) {
            emitFamily(family, loops, minX, minY, maxX, maxY, hits, spans, out)
        }
        return out.toArray()
    }

    private fun emitFamily(
        family: HatchPatternLine,
        loops: List<FloatArray>,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        hits: DoubleBag,
        spans: DoubleBag,
        out: FloatBag,
    ) {
        val angle = Math.toRadians(family.angle.toDouble())
        val ux = cos(angle)
        val uy = sin(angle)
        val vx = family.offsetX.toDouble()
        val vy = family.offsetY.toDouble()
        val spacing = hypot(vx, vy)

        // 间距退化 → 只画一条过起点的直线；否则按 k 覆盖包围盒
        var kStart = 0.0
        var kCount = 1
        if (spacing > 1e-6) {
            var minK = Double.MAX_VALUE
            var maxK = -Double.MAX_VALUE
            for (corner in 0 until 4) {
                val cx = if (corner and 1 == 0) minX.toDouble() else maxX.toDouble()
                val cy = if (corner and 2 == 0) minY.toDouble() else maxY.toDouble()
                val k = ((cx - family.originX) * vx + (cy - family.originY) * vy) / (spacing * spacing)
                if (k < minK) minK = k
                if (k > maxK) maxK = k
            }
            if (!minK.isFinite() || !maxK.isFinite()) return
            kStart = floor(minK)
            kCount = (ceil(maxK) - kStart + 1).toInt().coerceIn(1, MAX_LINES_PER_FAMILY)
        }

        // 线方向上的参数长度：用包围盒对角线兜底，保证整块区域都被扫到。
        // 注意取包围盒中心在图案线上的投影作为中点——图案原点常常远在填充区之外，
        // 以原点为中心会让线段根本扫不到填充区（之前竖线图案全空的根因）。
        val diag = hypot((maxX - minX).toDouble(), (maxY - minY).toDouble())
        val midX = (minX + maxX) * 0.5
        val midY = (minY + maxY) * 0.5
        for (n in 0 until kCount) {
            val k = kStart + n
            val ox = family.originX + k * vx
            val oy = family.originY + k * vy
            val tMid = (midX - ox) * ux + (midY - oy) * uy
            val ax = ox + ux * (tMid - diag)
            val ay = oy + uy * (tMid - diag)
            val bx = ox + ux * (tMid + diag)
            val by = oy + uy * (tMid + diag)
            clipsSegments(loops, ax, ay, bx, by, hits, spans)
            val pairCount = spans.size / 2
            for (p in 0 until pairCount) {
                val t0 = spans.data[p * 2].coerceIn(0.0, 1.0)
                val t1 = spans.data[p * 2 + 1].coerceIn(0.0, 1.0)
                if (t1 > t0) emitSpan(ax, ay, bx, by, t0, t1, family.dashes, out)
            }
        }
    }

    /** 求线段 a→b 与全部环的交点参数，按奇偶把内部区间成对写进 [spans]（先清空）。 */
    private fun clipsSegments(
        loops: List<FloatArray>,
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        hits: DoubleBag,
        spans: DoubleBag,
    ) {
        hits.clear()
        val dx = bx - ax
        val dy = by - ay
        for (loop in loops) {
            val n = loop.size / 2
            if (n < 2) continue
            var px = loop[0].toDouble()
            var py = loop[1].toDouble()
            for (j in 1..n) {
                val qx = loop[(j % n) * 2].toDouble()
                val qy = loop[(j % n) * 2 + 1].toDouble()
                val ex = qx - px
                val ey = qy - py
                val denom = dx * ey - dy * ex
                if (abs(denom) > 1e-12) {
                    val wx = px - ax
                    val wy = py - ay
                    val t = (wx * ey - wy * ex) / denom
                    val u = (wx * dy - wy * dx) / denom
                    if (t >= 0.0 && t <= 1.0 && u >= -1e-9 && u <= 1.0 + 1e-9) hits.add(t)
                }
                px = qx
                py = qy
            }
        }
        spans.clear()
        if (hits.size < 2) return
        hits.sort()
        var i = 0
        while (i + 1 < hits.size) {
            val t0 = hits.data[i]
            val t1 = hits.data[i + 1]
            // 顶点处两条边各交一次，间距过小的相邻交点视为重复
            if (t1 - t0 > 1e-9) {
                spans.add(t0)
                spans.add(t1)
                i += 2
            } else {
                i++
            }
        }
    }

    private fun emitSpan(
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        t0: Double,
        t1: Double,
        dashes: FloatArray,
        out: FloatBag,
    ) {
        val x0 = ax + (bx - ax) * t0
        val y0 = ay + (by - ay) * t0
        val x1 = ax + (bx - ax) * t1
        val y1 = ay + (by - ay) * t1
        if (dashes.isEmpty() || dashes[0] <= 0f) {
            out.add4(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat())
            return
        }
        // 图案自带虚线：沿段切分，dashes 为 on/off 交替长度，末段不足时循环
        val len = hypot(x1 - x0, y1 - y0)
        if (len <= 1e-9) return
        val ux = (x1 - x0) / len
        val uy = (y1 - y0) / len
        var pos = 0.0
        var di = 0
        var on = true
        while (pos < len - 1e-9) {
            val step = max(dashes[di].toDouble(), 1e-6)
            val next = min(len, pos + step)
            if (on) {
                out.add4(
                    (x0 + ux * pos).toFloat(), (y0 + uy * pos).toFloat(),
                    (x0 + ux * next).toFloat(), (y0 + uy * next).toFloat(),
                )
            }
            pos = next
            di++
            if (di >= dashes.size) di = 0
            on = !on
        }
    }
}

/** 可增长、可排序的 double 袋（图案裁剪用，避免每族都分配新数组）。 */
class DoubleBag(initialCapacity: Int = 32) {
    var data: DoubleArray = DoubleArray(initialCapacity)
        private set
    var size: Int = 0
        private set

    fun add(value: Double) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun clear() {
        size = 0
    }

    fun sort() {
        java.util.Arrays.sort(data, 0, size)
    }
}

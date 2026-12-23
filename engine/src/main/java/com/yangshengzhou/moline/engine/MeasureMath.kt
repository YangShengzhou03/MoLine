package com.yangshengzhou.moline.engine

import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import kotlin.math.hypot
import java.util.Locale

/** 长度显示单位（ADR-016）。假设图纸单位为毫米。 */
enum class MeasureUnit(
    val suffix: String,
    val lengthFactor: Float,
) {
    MM("mm", 1f),
    CM("cm", 0.1f),
    M("m", 0.001f),
    IN("in", 1f / 25.4f),
    ;

    companion object {
        fun fromName(name: String?): MeasureUnit =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: MM
    }
}

/** 纯测量/工程计算函数（无 Android 依赖，可 JVM 单测）。 */
object MeasureMath {

    /** 折线累计长度（开放折线；两点输入即为两点间距离）。 */
    fun length(points: FloatArray): Float = polylineLength(points, closed = false)

    /** 无单位格式化（保留两位小数）；非有限值显示为 "--"。 */
    fun format(value: Float): String =
        if (value.isFinite()) String.format(Locale.US, "%.2f", value) else "--"

    /**
     * 带单位格式化（小数位数 0~2 可配置）；
     * 非有限值（NaN/Infinity，异常数据兜底）显示为 "-- 单位"。
     */
    fun formatUnit(
        value: Float,
        unit: MeasureUnit = MeasureUnit.MM,
        decimals: Int = 2,
    ): String {
        val suffix = unit.suffix
        if (!value.isFinite()) return "-- $suffix"
        val d = decimals.coerceIn(0, 2)
        val converted = (value * unit.lengthFactor)
        if (!converted.isFinite()) return "-- $suffix"
        return String.format(Locale.US, "%.${d}f %s", converted, suffix)
    }

    /**
     * 面积格式化：按长度单位因子的平方换算，单位加平方符号（mm² / cm² / m² / in²）。
     * 非有限值显示为 "-- 单位²"。
     */
    fun formatArea(
        value: Float,
        unit: MeasureUnit = MeasureUnit.MM,
        decimals: Int = 2,
    ): String {
        val suffix = unit.suffix + "²"
        if (!value.isFinite()) return "-- $suffix"
        val d = decimals.coerceIn(0, 2)
        val f = unit.lengthFactor
        val converted = value * f * f
        if (!converted.isFinite()) return "-- $suffix"
        return String.format(Locale.US, "%.${d}f %s", converted, suffix)
    }

    /**
     * 圆形对象直径（世界单位）：
     * - CIRCLE：圆由内接多边形离散逼近，取顶点质心到最远顶点的距离作半径，
     *   直径 = 2 × 半径（比包围盒宽更精确，不受离散化压扁影响）；
     * - ELLIPSE：取包围盒长边作长轴直径；
     * - 其他类型或顶点不足以构成圆（< 4 顶点）返回 0f，由调用方提示"请选择圆形对象"。
     */
    fun diameter(g: GeometryModel?, entityIndex: Int): Float {
        if (g == null || entityIndex < 0 || entityIndex >= g.entityCount) return 0f
        val type = g.typeOf(entityIndex)
        val off = g.entityOffsets[entityIndex]
        val n = g.entityCounts[entityIndex]
        if (n < 4) return 0f
        return when (type) {
            EntityType.CIRCLE -> {
                // 质心
                var cx = 0f
                var cy = 0f
                for (i in 0 until n) {
                    cx += g.vertices[off + i * 2]
                    cy += g.vertices[off + i * 2 + 1]
                }
                cx /= n
                cy /= n
                // 最远顶点距离 = 半径
                var r2 = 0f
                for (i in 0 until n) {
                    val dx = g.vertices[off + i * 2] - cx
                    val dy = g.vertices[off + i * 2 + 1] - cy
                    val d2 = dx * dx + dy * dy
                    if (d2 > r2) r2 = d2
                }
                val r = kotlin.math.sqrt(r2)
                (2f * r).takeIf { it.isFinite() } ?: 0f
            }
            EntityType.ELLIPSE -> {
                val b = g.boundsOf(entityIndex)
                maxOf(b.width, b.height).takeIf { it.isFinite() } ?: 0f
            }
            else -> 0f
        }
    }

    // ---- 连续测量 / 面积 / 点到线距离 / 对象捕捉 ----

    /**
     * 闭合折线面积（鞋带公式绝对值，世界单位平方）。
     * 少于 3 个顶点返回 0；非有限结果返回 0（异常数据兜底）。
     */
    fun polygonArea(points: FloatArray): Float {
        val n = points.size / 2
        if (n < 3) return 0f
        var sum = 0.0
        var i = 0
        while (i < n) {
            val j = (i + 1) % n
            val x1 = points[i * 2].toDouble()
            val y1 = points[i * 2 + 1].toDouble()
            val x2 = points[j * 2].toDouble()
            val y2 = points[j * 2 + 1].toDouble()
            sum += x1 * y2 - x2 * y1
            i++
        }
        val a = (sum / 2.0).toFloat()
        return if (a.isFinite()) kotlin.math.abs(a) else 0f
    }

    /**
     * 折线长度：开放折线为累计段长；[closed] 为 true 时补首尾闭合段（周长）。
     * 与 [length] 的区别仅在闭合语义（两点输入且 closed=true 时返回 0）。
     */
    fun polylineLength(points: FloatArray, closed: Boolean): Float {
        // 按完整顶点数向下取整：奇数长度数组忽略末尾残缺分量，避免越界
        val n = points.size / 2
        if (n < 2) return 0f
        var sum = 0f
        var i = 1
        while (i < n) {
            val dx = points[i * 2] - points[(i - 1) * 2]
            val dy = points[i * 2 + 1] - points[(i - 1) * 2 + 1]
            sum += hypot(dx, dy)
            i++
        }
        if (closed && n >= 3) {
            sum += hypot(points[(n - 1) * 2] - points[0], points[(n - 1) * 2 + 1] - points[1])
        }
        return sum.takeIf { it.isFinite() } ?: 0f
    }

    /** 点到实体的最短距离与最近点（世界坐标）。 */
    data class PointDistance(val distance: Float, val x: Float, val y: Float)

    /** 点到实体（折线段集合）的最短距离及最近点；实体无顶点时距离为 [Float.MAX_VALUE]。 */
    fun distanceToEntity(g: GeometryModel, entityIndex: Int, px: Float, py: Float): PointDistance {
        if (entityIndex < 0 || entityIndex >= g.entityCount) {
            return PointDistance(Float.MAX_VALUE, px, py)
        }
        val n = g.entityCounts[entityIndex]
        if (n <= 0) return PointDistance(Float.MAX_VALUE, px, py)
        val off = g.entityOffsets[entityIndex]
        if (n == 1) {
            val x = g.vertices[off]
            val y = g.vertices[off + 1]
            return PointDistance(hypot(x - px, y - py), x, y)
        }
        var best = Float.MAX_VALUE
        var bx = px
        var by = py
        var ax = g.vertices[off]
        var ay = g.vertices[off + 1]
        var i = 1
        while (i < n) {
            val bxp = g.vertices[off + i * 2]
            val byp = g.vertices[off + i * 2 + 1]
            val c = closestOnSegment(ax, ay, bxp, byp, px, py)
            if (c.distance < best) {
                best = c.distance
                bx = c.x
                by = c.y
            }
            ax = bxp
            ay = byp
            i++
        }
        // 圆由首尾顶点闭合，需补最后一段
        if (g.typeOf(entityIndex) == EntityType.CIRCLE) {
            val c = closestOnSegment(ax, ay, g.vertices[off], g.vertices[off + 1], px, py)
            if (c.distance < best) {
                best = c.distance
                bx = c.x
                by = c.y
            }
        }
        return PointDistance(best, bx, by)
    }

    /** 点到线段的最近点。 */
    private fun closestOnSegment(
        ax: Float, ay: Float,
        bx: Float, by: Float,
        px: Float, py: Float,
    ): PointDistance {
        val abx = bx - ax
        val aby = by - ay
        val len2 = abx * abx + aby * aby
        if (len2 <= 0f) return PointDistance(hypot(px - ax, py - ay), ax, ay)
        var t = ((px - ax) * abx + (py - ay) * aby) / len2
        t = t.coerceIn(0f, 1f)
        val cx = ax + t * abx
        val cy = ay + t * aby
        return PointDistance(hypot(px - cx, py - cy), cx, cy)
    }

    /** 对象捕捉类型。 */
    enum class SnapKind { ENDPOINT, MIDPOINT, INTERSECTION, CENTER }

    /** 捕捉结果：吸附点世界坐标 + 类型。 */
    data class SnapCandidate(val x: Float, val y: Float, val kind: SnapKind, val distance: Float)

    /** 捕捉候选实体数与线段数上限：小容差下候选很少，上限仅防密集图退化。 */
    private const val SNAP_MAX_ENTITIES = 96
    private const val SNAP_MAX_SEGMENTS = 768

    /**
     * 对象捕捉：在 (x, y) 附近 [tol] 世界单位内寻找端点 / 中点 / 交点 / 圆心，
     * 返回最近候选；无候选返回 null。[rtree] 非空时先做包围盒粗筛。
     */
    fun snapPoint(
        g: GeometryModel,
        x: Float,
        y: Float,
        tol: Float,
        rtree: com.yangshengzhou.moline.core.RTree? = null,
    ): SnapCandidate? {
        if (tol <= 0f || !tol.isFinite()) return null
        if (g.entityCount == 0) return null
        val box = com.yangshengzhou.moline.core.BoundingBox(x - tol, y - tol, x + tol, y + tol)
        val candidates = ArrayList<Int>(64)
        if (rtree != null) {
            rtree.queryVisible(box, candidates)
        } else {
            for (i in 0 until g.entityCount) candidates.add(i)
        }
        if (candidates.isEmpty()) return null

        var best: SnapCandidate? = null
        var bestD = tol
        fun offer(cx: Float, cy: Float, kind: SnapKind) {
            val d = hypot(cx - x, cy - y)
            if (d <= bestD) {
                bestD = d
                best = SnapCandidate(cx, cy, kind, d)
            }
        }

        // 段收集：扁平缓冲避免逐段对象分配；只保留与查询盒相交的段，
        // 交点必须落在 tol 范围内才会被采用。
        val segBuf = FloatArray(SNAP_MAX_SEGMENTS * 4)
        val segBox = FloatArray(SNAP_MAX_SEGMENTS * 4)
        var segCount = 0
        var entityCount = 0
        for (e in candidates) {
            if (entityCount >= SNAP_MAX_ENTITIES) break
            // 快照切换瞬间 R-tree 可能来自旧模型，跳过越界下标，绝不索引崩溃。
            if (e < 0 || e >= g.entityCount) continue
            val n = g.entityCounts[e]
            if (n <= 0) continue
            entityCount++
            val off = g.entityOffsets[e]
            val type = g.typeOf(e)
            offer(g.vertices[off], g.vertices[off + 1], SnapKind.ENDPOINT)
            offer(g.vertices[off + (n - 1) * 2], g.vertices[off + (n - 1) * 2 + 1], SnapKind.ENDPOINT)
            if ((type == EntityType.CIRCLE || type == EntityType.ARC) && n >= 2) {
                var cx = 0f
                var cy = 0f
                for (i in 0 until n) {
                    cx += g.vertices[off + i * 2]
                    cy += g.vertices[off + i * 2 + 1]
                }
                offer(cx / n, cy / n, SnapKind.CENTER)
            }
            var i = 1
            while (i < n) {
                val ax = g.vertices[off + (i - 1) * 2]
                val ay = g.vertices[off + (i - 1) * 2 + 1]
                val bx = g.vertices[off + i * 2]
                val by = g.vertices[off + i * 2 + 1]
                offer((ax + bx) / 2f, (ay + by) / 2f, SnapKind.MIDPOINT)
                if (segCount < SNAP_MAX_SEGMENTS) {
                    segCount = addSegmentIfNeeded(segBuf, segBox, segCount, ax, ay, bx, by, box)
                }
                i++
            }
            if (type == EntityType.CIRCLE && n >= 2 && segCount < SNAP_MAX_SEGMENTS) {
                val ax = g.vertices[off + (n - 1) * 2]
                val ay = g.vertices[off + (n - 1) * 2 + 1]
                segCount = addSegmentIfNeeded(segBuf, segBox, segCount, ax, ay, g.vertices[off], g.vertices[off + 1], box)
            }
        }

        // 段对求交：先包围盒剪枝（绝大多数段对不相交），再精确求交；结果写入复用缓冲，零分配。
        val out = FloatArray(2)
        var a = 0
        while (a < segCount) {
            val a4 = a * 4
            var b = a + 1
            while (b < segCount) {
                val b4 = b * 4
                if (segBox[a4 + 2] >= segBox[b4] && segBox[a4] <= segBox[b4 + 2] &&
                    segBox[a4 + 3] >= segBox[b4 + 1] && segBox[a4 + 1] <= segBox[b4 + 3] &&
                    intersectSegments(segBuf, a4, segBuf, b4, out)
                ) {
                    offer(out[0], out[1], SnapKind.INTERSECTION)
                }
                b++
            }
            a++
        }
        return best
    }

    /** 段包围盒与查询盒相交时写入缓冲并返回新的段数；不相交返回原段数。 */
    private fun addSegmentIfNeeded(
        segBuf: FloatArray,
        segBox: FloatArray,
        index: Int,
        ax: Float, ay: Float, bx: Float, by: Float,
        box: com.yangshengzhou.moline.core.BoundingBox,
    ): Int {
        val minX = minOf(ax, bx)
        val maxX = maxOf(ax, bx)
        val minY = minOf(ay, by)
        val maxY = maxOf(ay, by)
        if (maxX < box.minX || minX > box.maxX || maxY < box.minY || minY > box.maxY) return index
        val s = index * 4
        segBuf[s] = ax; segBuf[s + 1] = ay; segBuf[s + 2] = bx; segBuf[s + 3] = by
        segBox[s] = minX; segBox[s + 1] = minY; segBox[s + 2] = maxX; segBox[s + 3] = maxY
        return index + 1
    }

    /** 两线段交点（含端点）写入 out；平行/不相交返回 false。 */
    private fun intersectSegments(s1: FloatArray, o1: Int, s2: FloatArray, o2: Int, out: FloatArray): Boolean {
        val rx = s1[o1 + 2] - s1[o1]
        val ry = s1[o1 + 3] - s1[o1 + 1]
        val sx = s2[o2 + 2] - s2[o2]
        val sy = s2[o2 + 3] - s2[o2 + 1]
        val den = rx * sy - ry * sx
        if (kotlin.math.abs(den) < 1e-12f) return false
        val qpx = s2[o2] - s1[o1]
        val qpy = s2[o2 + 1] - s1[o1 + 1]
        val t = (qpx * sy - qpy * sx) / den
        val u = (qpx * ry - qpy * rx) / den
        if (t < 0f || t > 1f || u < 0f || u > 1f) return false
        out[0] = s1[o1] + t * rx
        out[1] = s1[o1 + 1] + t * ry
        return true
    }
}

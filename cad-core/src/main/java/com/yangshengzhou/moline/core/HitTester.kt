package com.yangshengzhou.moline.core

import kotlin.math.hypot

/**
 * 实体拾取：世界坐标点 + 容差 → 最近几何实体（ADR-013）。
 * 纯 Kotlin，无 Android 依赖，便于单元测试。
 *
 * [rtree] 非空时先做点矩形粗筛，再对候选实体精算点到折线段距离；
 * 传 null 则遍历全部实体（小图或测试用）。
 */
object HitTester {

    data class PickResult(
        val entityIndex: Int,
        val type: EntityType,
        val layerIndex: Int,
        val distance: Float,
        val vertexCount: Int,
        /** 折线累计长度；闭合类型（圆）含首尾段。 */
        val length: Float,
    )

    fun pick(
        g: GeometryModel,
        x: Float,
        y: Float,
        tol: Float,
        rtree: RTree? = null,
    ): PickResult? {
        if (g.entityCount == 0 || tol < 0f) return null
        val candidates: ArrayList<Int> = ArrayList(64)
        if (rtree != null) {
            rtree.queryVisible(BoundingBox(x - tol, y - tol, x + tol, y + tol), candidates)
        } else {
            for (i in 0 until g.entityCount) candidates.add(i)
        }

        var best: PickResult? = null
        var bestDist = tol
        for (e in candidates) {
            // 快照切换瞬间 R-tree 可能来自旧模型，跳过越界下标，绝不索引崩溃。
            if (e < 0 || e >= g.entityCount) continue
            val d = distanceToEntity(g, e, x, y)
            if (d <= bestDist) {
                bestDist = d
                best = resultFor(g, e, d)
            }
        }
        return best
    }

    private fun resultFor(g: GeometryModel, e: Int, distance: Float): PickResult {
        val type = g.typeOf(e)
        val closed = type == EntityType.CIRCLE
        return PickResult(
            entityIndex = e,
            type = type,
            layerIndex = g.layerOf(e),
            distance = distance,
            vertexCount = g.entityCounts[e],
            length = polylineLength(g, e, closed),
        )
    }

    private fun distanceToEntity(g: GeometryModel, e: Int, x: Float, y: Float): Float {
        val n = g.entityCounts[e]
        if (n <= 0) return Float.MAX_VALUE
        val off = g.entityOffsets[e]
        if (n == 1) {
            return hypot(g.vertices[off] - x, g.vertices[off + 1] - y)
        }
        var min = Float.MAX_VALUE
        var px = g.vertices[off]
        var py = g.vertices[off + 1]
        var i = 1
        while (i < n) {
            val qx = g.vertices[off + i * 2]
            val qy = g.vertices[off + i * 2 + 1]
            val d = distToSegment(px, py, qx, qy, x, y)
            if (d < min) min = d
            px = qx
            py = qy
            i++
        }
        if (g.typeOf(e) == EntityType.CIRCLE) {
            val qx = g.vertices[off]
            val qy = g.vertices[off + 1]
            val d = distToSegment(px, py, qx, qy, x, y)
            if (d < min) min = d
        }
        return min
    }

    private fun polylineLength(g: GeometryModel, e: Int, closed: Boolean): Float {
        val n = g.entityCounts[e]
        if (n < 2) return 0f
        val off = g.entityOffsets[e]
        var sum = 0f
        var i = 1
        while (i < n) {
            val dx = g.vertices[off + i * 2] - g.vertices[off + (i - 1) * 2]
            val dy = g.vertices[off + i * 2 + 1] - g.vertices[off + (i - 1) * 2 + 1]
            sum += hypot(dx, dy)
            i++
        }
        if (closed) {
            val dx = g.vertices[off + (n - 1) * 2] - g.vertices[off]
            val dy = g.vertices[off + (n - 1) * 2 + 1] - g.vertices[off + 1]
            sum += hypot(dx, dy)
        }
        return sum
    }

    private fun distToSegment(
        ax: Float, ay: Float,
        bx: Float, by: Float,
        px: Float, py: Float,
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val len2 = abx * abx + aby * aby
        if (len2 == 0f) return hypot(px - ax, py - ay)
        var t = ((px - ax) * abx + (py - ay) * aby) / len2
        t = t.coerceIn(0f, 1f)
        val cx = ax + t * abx
        val cy = ay + t * aby
        return hypot(px - cx, py - cy)
    }
}

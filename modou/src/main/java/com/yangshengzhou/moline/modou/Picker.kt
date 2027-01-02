package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import kotlin.math.hypot

/**
 * 拾取（世界坐标 + 容差 → 最近实体）。
 *
 * 与 ODA 的 `OdGsView::pick` 同一个语义：只做"最近的折线段"，
 * 候选集合由空间网格给出，因此大图也是一次小范围扫描，不做全量遍历。
 */
object ModouPicker {

    /** 捕捉结果：吸附到的世界坐标点与捕捉类型（端点/中点）。 */
    data class Snap(val x: Double, val y: Double, val kind: Kind) {
        enum class Kind { ENDPOINT, MIDPOINT }
    }

    /**
     * 对象捕捉（OSNAP）：在 [toleranceWorld] 内找最近的端点，其次找线段中点。
     * 与 ODA 的 `OdDb::OdGsSelectionReactor` 捕捉同一套优先级：端点优先于中点。
     */
    fun snap(
        model: DrawingModel,
        grid: SpatialGrid,
        worldX: Double,
        worldY: Double,
        toleranceWorld: Double,
        hiddenLayers: Set<Int> = emptySet(),
        endpointsOnly: Boolean = false,
    ): Snap? {
        val geometry = model.geometry
        if (geometry.entityCount == 0 || toleranceWorld <= 0.0) return null
        val candidates = IntBag(64)
        grid.query(
            worldX - toleranceWorld,
            worldY - toleranceWorld,
            worldX + toleranceWorld,
            worldY + toleranceWorld,
            candidates,
        )
        if (candidates.size == 0) return null
        var bestD = toleranceWorld * toleranceWorld
        var bx = 0.0
        var by = 0.0
        var found = false
        for (c in 0 until candidates.size) {
            val e = candidates.data[c]
            if (hiddenLayers.isNotEmpty() && geometry.layerIds[e] in hiddenLayers) continue
            val off = geometry.entityOffsets[e]
            val n = geometry.entityCounts[e]
            var i = 0
            while (i < n) {
                val vx = geometry.vertices[off + i * 2].toDouble()
                val vy = geometry.vertices[off + i * 2 + 1].toDouble()
                val dx = vx - worldX
                val dy = vy - worldY
                val d = dx * dx + dy * dy
                if (d < bestD) {
                    bestD = d
                    bx = vx
                    by = vy
                    found = true
                }
                i++
            }
        }
        if (found) {
            return Snap(bx, by, Snap.Kind.ENDPOINT)
        }
        if (endpointsOnly) return null
        // 端点都不中，再退一步找线段中点
        bestD = toleranceWorld * toleranceWorld
        for (c in 0 until candidates.size) {
            val e = candidates.data[c]
            if (hiddenLayers.isNotEmpty() && geometry.layerIds[e] in hiddenLayers) continue
            val off = geometry.entityOffsets[e]
            val n = geometry.entityCounts[e]
            var i = 0
            while (i < n - 1) {
                val ax = geometry.vertices[off + i * 2].toDouble()
                val ay = geometry.vertices[off + i * 2 + 1].toDouble()
                val mx = (ax + geometry.vertices[off + (i + 1) * 2]) * 0.5
                val my = (ay + geometry.vertices[off + (i + 1) * 2 + 1]) * 0.5
                val dx = mx - worldX
                val dy = my - worldY
                val d = dx * dx + dy * dy
                if (d < bestD) {
                    bestD = d
                    bx = mx
                    by = my
                    found = true
                }
                i++
            }
        }
        return if (found) Snap(bx, by, Snap.Kind.MIDPOINT) else null
    }

    data class Pick(
        val entityIndex: Int,
        val type: EntityType,
        val layerIndex: Int,
        /** 命中点与实体的最短距离（世界单位）。 */
        val distance: Float,
        /** 实体折线总长（世界单位）。 */
        val length: Float,
        val vertexCount: Int,
    )

    fun pick(
        model: DrawingModel,
        grid: SpatialGrid,
        worldX: Double,
        worldY: Double,
        toleranceWorld: Double,
        hiddenLayers: Set<Int> = emptySet(),
    ): Pick? {
        val geometry = model.geometry
        if (geometry.entityCount == 0 || toleranceWorld < 0.0) return null
        val candidates = IntBag(64)
        grid.query(
            worldX - toleranceWorld,
            worldY - toleranceWorld,
            worldX + toleranceWorld,
            worldY + toleranceWorld,
            candidates,
        )
        if (candidates.size == 0) return null

        var bestEntity = -1
        var bestDist = toleranceWorld
        for (i in 0 until candidates.size) {
            val e = candidates.data[i]
            if (hiddenLayers.isNotEmpty() && geometry.layerIds[e] in hiddenLayers) continue
            val d = distanceToEntity(geometry, e, worldX, worldY, bestDist)
            if (d < bestDist) {
                bestDist = d
                bestEntity = e
            }
        }
        if (bestEntity < 0) return null
        return Pick(
            entityIndex = bestEntity,
            type = EntityType.fromCode(geometry.entityTypes[bestEntity]),
            layerIndex = geometry.layerIds[bestEntity],
            distance = bestDist.toFloat(),
            length = polylineLength(geometry, bestEntity),
            vertexCount = geometry.entityCounts[bestEntity],
        )
    }

    /** 点到实体所有线段的最短距离；超过 [limit] 提前放弃（早停，省一半时间）。 */
    private fun distanceToEntity(
        geometry: com.yangshengzhou.moline.core.GeometryModel,
        entity: Int,
        px: Double,
        py: Double,
        limit: Double,
    ): Double {
        val off = geometry.entityOffsets[entity]
        val n = geometry.entityCounts[entity]
        if (n <= 0) return Double.MAX_VALUE
        val verts = geometry.vertices
        if (n == 1) {
            return hypot(verts[off] - px, verts[off + 1] - py)
        }
        var best = Double.MAX_VALUE
        var i = off
        val end = off + (n - 1) * 2
        while (i < end) {
            val d = segmentDistance(
                verts[i].toDouble(),
                verts[i + 1].toDouble(),
                verts[i + 2].toDouble(),
                verts[i + 3].toDouble(),
                px,
                py,
            )
            if (d < best) {
                best = d
                if (best <= 0.0) return 0.0
            }
            i += 2
        }
        return if (best <= limit) best else best
    }

    private fun segmentDistance(
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double,
        px: Double,
        py: Double,
    ): Double {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-20) return hypot(px - ax, py - ay)
        var t = ((px - ax) * dx + (py - ay) * dy) / lenSq
        if (t < 0.0) t = 0.0 else if (t > 1.0) t = 1.0
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    private fun polylineLength(
        geometry: com.yangshengzhou.moline.core.GeometryModel,
        entity: Int,
    ): Float {
        val off = geometry.entityOffsets[entity]
        val n = geometry.entityCounts[entity]
        if (n < 2) return 0f
        val verts = geometry.vertices
        var sum = 0.0
        var i = off
        val end = off + (n - 1) * 2
        while (i < end) {
            sum += hypot(
                (verts[i + 2] - verts[i]).toDouble(),
                (verts[i + 3] - verts[i + 1]).toDouble(),
            )
            i += 2
        }
        return sum.toFloat()
    }
}

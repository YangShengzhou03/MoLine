package com.yangshengzhou.moline.core

/**
 * 紧凑几何模型：解析一次构建，之后只读，渲染线程无锁访问。
 *
 * 布局（见 docs/02-模块详细设计.md）：
 * - [vertices] 单张 FloatArray，各实体顶点连续存放（x,y,x,y,...）
 * - [entityTypes]/[entityOffsets]/[entityCounts]/[layerIds]/[colorIndices]/[lineWidths]
 *   为平行数组，下标 = 实体序号
 * - [textEntities] 文字旁路表
 */
class GeometryModel(
    val vertices: FloatArray,
    val entityTypes: IntArray,
    val entityOffsets: IntArray,
    val entityCounts: IntArray,
    val layerIds: IntArray,
    val colorIndices: IntArray,
    val lineWidths: FloatArray,
    val textEntities: List<TextEntity>,
    val linetypeIds: IntArray = IntArray(0),
    /** 块内嵌套 INSERT 记录（仅块模型携带；主模型/布局由外层单独承载）。 */
    val inserts: List<InsertRecord> = emptyList(),
    /** HATCH 填充环表：实体号 → 全部边界环（扁平 x,y，闭合）；外环为实体顶点。 */
    val hatchLoops: List<HatchLoops> = emptyList(),
) {
    val entityCount: Int get() = entityTypes.size

    /** 实体线型表序号（0 = 实线）；旧数据无数组时全部按实线。 */
    fun linetypeOf(index: Int): Int =
        if (index in linetypeIds.indices) linetypeIds[index] else 0

    init {
        require(
            entityTypes.size == entityOffsets.size &&
                entityTypes.size == entityCounts.size &&
                entityTypes.size == layerIds.size &&
                entityTypes.size == colorIndices.size &&
                entityTypes.size == lineWidths.size,
        ) { "parallel arrays must have equal length" }
        // 损坏缓存（截断/越界）必须在此拒绝，避免渲染/拾取阶段才越界崩溃。
        // 用 (vertices.size - off) / 2 判定，避免 n * 2 在 n 极大时 Int 溢出绕过校验。
        for (e in entityTypes.indices) {
            val off = entityOffsets[e]
            val n = entityCounts[e]
            require(off in 0..vertices.size && n >= 0 && n <= (vertices.size - off) / 2) {
                "entity $e range [$off, $n) exceeds vertices ${vertices.size}"
            }
        }
    }

    fun typeOf(index: Int): EntityType = EntityType.fromCode(entityTypes[index])
    fun layerOf(index: Int): Int = layerIds[index]

    /**
     * 实体包围盒。非有限顶点（NaN/Inf，异常数据）忽略；无非有限顶点时返回空盒
     * （[BoundingBox.isEmpty] 为 true），避免 NaN 污染上游最小盒/RTree。
     */
    fun boundsOf(index: Int): BoundingBox {
        val off = entityOffsets[index]
        val n = entityCounts[index]
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var seen = false
        var i = off
        val end = off + n * 2
        while (i < end) {
            val x = vertices[i]
            val y = vertices[i + 1]
            if (x.isFinite() && y.isFinite()) {
                seen = true
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            i += 2
        }
        return if (seen) BoundingBox(minX, minY, maxX, maxY)
        else BoundingBox(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    }
}

/** HATCH 填充环表项：entityIndex 指向 HATCH 实体，loops 为全部边界环（外环在首位）。 */
data class HatchLoops(
    val entityIndex: Int,
    val loops: List<FloatArray>,
    /** 实心填充（70=1）；false 时按 [pattern] 绘制图案线。 */
    val solidFill: Boolean = true,
    val pattern: HatchPattern? = null,
)

/** HATCH 图案定义：若干图案线族（旋转与比例已在解析时烘焙进各线）。 */
data class HatchPattern(val lines: List<HatchPatternLine>)

/** 单条图案线族：角度（度）、原点、线间距向量、虚线段长（on/off 交替）。 */
data class HatchPatternLine(
    val angle: Float,
    val originX: Float,
    val originY: Float,
    val offsetX: Float,
    val offsetY: Float,
    val dashes: FloatArray,
)

data class BoundingBox(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    val isEmpty: Boolean get() = minX > maxX || minY > maxY

    /** 并集：任一角点为非有限值时退化为另一盒，避免 NaN 静默污染。 */
    fun union(other: BoundingBox): BoundingBox {
        val (ax, ay, aX, aY) = this
        val (bx, by, bX, bY) = other
        return BoundingBox(
            if (ax.isFinite() && bx.isFinite()) minOf(ax, bx) else if (ax.isFinite()) ax else bx,
            if (ay.isFinite() && by.isFinite()) minOf(ay, by) else if (ay.isFinite()) ay else by,
            if (aX.isFinite() && bX.isFinite()) maxOf(aX, bX) else if (aX.isFinite()) aX else bX,
            if (aY.isFinite() && bY.isFinite()) maxOf(aY, bY) else if (aY.isFinite()) aY else bY,
        )
    }
}

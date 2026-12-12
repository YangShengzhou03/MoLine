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
) {
    val entityCount: Int get() = entityTypes.size

    /** 实体线型表序号（0 = 实线）；旧数据无数组时全部按实线。 */
    fun linetypeOf(index: Int): Int =
        if (index < linetypeIds.size) linetypeIds[index] else 0

    init {
        require(
            entityTypes.size == entityOffsets.size &&
                entityTypes.size == entityCounts.size &&
                entityTypes.size == layerIds.size &&
                entityTypes.size == colorIndices.size &&
                entityTypes.size == lineWidths.size,
        ) { "parallel arrays must have equal length" }
    }

    fun typeOf(index: Int): EntityType = EntityType.fromCode(entityTypes[index])
    fun layerOf(index: Int): Int = layerIds[index]

    fun boundsOf(index: Int): BoundingBox {
        val off = entityOffsets[index]
        val n = entityCounts[index]
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = off
        val end = off + n * 2
        while (i < end) {
            val x = vertices[i]
            val y = vertices[i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            i += 2
        }
        return BoundingBox(minX, minY, maxX, maxY)
    }
}

data class BoundingBox(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    val isEmpty: Boolean get() = minX > maxX || minY > maxY

    fun union(other: BoundingBox): BoundingBox = BoundingBox(
        minOf(minX, other.minX),
        minOf(minY, other.minY),
        maxOf(maxX, other.maxX),
        maxOf(maxY, other.maxY),
    )
}

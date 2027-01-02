package com.yangshengzhou.moline.modou

/**
 * 一批同样式线段（一个 draw call 的粒度）。
 * 顶点存的是**相对瓦片原点的 float 偏移**，4 个 float 一段：x0,y0,x1,y1。
 */
class LineChunk(
    val styleId: Int,
    val style: Style,
    val segments: FloatArray,
    val segmentCount: Int,
) {
    init {
        require(segments.size >= segmentCount * 4)
    }

    val byteSize: Long get() = segmentCount * 16L + 64L
}

/**
 * 一批同样式填充环（EVEN_ODD）：不三角化，直接用 stencil 奇偶翻转画，
 * 任意自交轮廓都能填对——这正是 ODA/ACIS 处理 HATCH 的常规做法。
 * 顶点是相对瓦片原点的 float 偏移，2 个 float 一点；环用起点+点数描述。
 */
class FillChunk(
    val entityIndex: Int,
    val styleId: Int,
    val style: Style,
    val vertices: FloatArray,
    val loopStart: IntArray,
    val loopCount: IntArray,
) {
    val byteSize: Long get() = vertices.size * 4L + loopStart.size * 8L + 64L
}

/**
 * 渲染瓦片（对标 ODA 的 `OdGsCache` 一层的产物）：一个空间格子内所有图元的显示列表。
 *
 * 之所以按格子切瓦片而不是整图一份：
 * - 平移/缩放不需要重建，命中缓存就零 CPU；
 * - 构建可以渐进（先画看得见的格子），大图打开不再"白屏三秒"；
 * - GPU 缓冲按瓦片上/下传，显存可控。
 */
class InkTile(
    /** 网格格子编号（cx + cy * cellsX） */
    val key: Long,
    val originX: Double,
    val originY: Double,
    val lines: Array<LineChunk>,
    val fills: Array<FillChunk>,
) {
    val segmentCount: Int get() = lines.sumOf { it.segmentCount }

    val byteSize: Long
        get() = 64L + lines.sumOf { it.byteSize } + fills.sumOf { it.byteSize }

    companion object {
        val EMPTY_FILLS = emptyArray<FillChunk>()
    }
}

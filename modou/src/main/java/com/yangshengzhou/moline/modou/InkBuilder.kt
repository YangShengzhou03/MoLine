package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.HatchLoops

/**
 * 样式来源：把"实体 → 外观"的决定权留给上层（Moline 侧沿用既有的 ACI/真彩/图层规则），
 * Modou 只负责按样式合批渲染。这样换皮不动引擎，引擎也不掺业务。
 */
interface ModouStyleSource {
    fun colorOf(entityIndex: Int): Int

    /** 线宽，世界单位；0 = 发丝线。 */
    fun widthWorldOf(entityIndex: Int): Float = 0f

    /** 虚线节奏 `[on, off]`，世界单位；null = 实线。 */
    fun dashOf(entityIndex: Int): FloatArray? = null
}

/** 最朴素的样式来源：统一墨线，实线，发丝宽。用于冒烟测试与无样式数据的兜底。 */
object PlainStyleSource : ModouStyleSource {
    override fun colorOf(entityIndex: Int): Int = 0xFF1B1B1B.toInt()
}

/**
 * 几何 → 显示列表的转换（对标 ODA 的 `OdGiConveyor` / `OdGsBaseVectorizer`）。
 *
 * 关键取舍：
 * - 顶点用**相对瓦片原点的 float**，大坐标图纸（如 1e7 量级的测绘坐标）也不丢精度；
 * - 先按样式分组再出 chunk，一个 chunk 一个 draw call，减少状态切换；
 * - 填充不做三角化：保留环，交给 GPU stencil 奇偶填充。
 */
object InkBuilder {

    fun buildTile(
        model: DrawingModel,
        grid: SpatialGrid,
        cellIndex: Int,
        originX: Double,
        originY: Double,
        styles: StylePool,
        styleIdOf: (Int) -> Int,
        hatchLookup: Map<Int, HatchLoops>,
        hiddenLayers: Set<Int> = emptySet(),
    ): InkTile {
        val geometry = model.geometry
        val lineBags = HashMap<Int, FloatBag>(16)
        val fillChunks = ArrayList<FillChunk>(4)
        val count = grid.cellEntityCount(cellIndex)

        // 裁剪盒（正好是这个格子的世界范围）：跨格的长线只在本瓦片留下"看得见的那一截"，
        // 既省顶点，也避免相邻瓦片重复画同一段产生叠加/发亮。
        val clip = DoubleArray(4)
        grid.cellBounds(cellIndex, clip)
        val clipped = DoubleArray(4)

        for (k in 0 until count) {
            val entity = grid.cellEntityAt(cellIndex, k)
            if (hiddenLayers.isNotEmpty() && geometry.layerIds[entity] in hiddenLayers) continue
            val type = EntityType.fromCode(geometry.entityTypes[entity])
            if (type == EntityType.TEXT || type == EntityType.MTEXT) continue

            val styleId = styleIdOf(entity)
            val style = styles[styleId]

            val hatch = hatchLookup[entity]
            if (hatch != null && hatch.loops.isNotEmpty()) {
                val pattern = hatch.pattern
                if (hatch.solidFill || pattern == null) {
                    val chunk = buildFill(entity, hatch, styleId, style, originX, originY)
                    if (chunk != null) fillChunks.add(chunk)
                } else {
                    // 图案填充：把图案线族展开成真实线段，走与普通线完全相同的管线
                    val segments = HatchPatterns.segments(hatch.loops, pattern)
                    if (segments.isEmpty()) {
                        // 图案定义缺失/退化（线族被导出器写成 0 条是常见情况）时按实心填充兜底：
                        // 宁可多一块色，也不能整片空白——空白会被当成"实体丢了"。
                        val chunk = buildFill(entity, hatch, styleId, style, originX, originY)
                        if (chunk != null) fillChunks.add(chunk)
                        continue
                    }
                    val bag = lineBags.getOrPut(styleId) { FloatBag(64) }
                    var i = 0
                    while (i + 3 < segments.size) {
                        if (clipSegment(
                                segments[i].toDouble(), segments[i + 1].toDouble(),
                                segments[i + 2].toDouble(), segments[i + 3].toDouble(),
                                clip[0], clip[1], clip[2], clip[3], clipped,
                            )
                        ) {
                            bag.add4(
                                (clipped[0] - originX).toFloat(),
                                (clipped[1] - originY).toFloat(),
                                (clipped[2] - originX).toFloat(),
                                (clipped[3] - originY).toFloat(),
                            )
                        }
                        i += 4
                    }
                }
                continue
            }

            val off = geometry.entityOffsets[entity]
            val n = geometry.entityCounts[entity]
            if (n <= 0) continue
            val bag = lineBags.getOrPut(styleId) { FloatBag(64) }
            val verts = geometry.vertices
            if (n == 1) {
                // 孤立点（POINT）：退化成零长度线段，由着色器扩成一个小方点。
                val wx = verts[off].toDouble()
                val wy = verts[off + 1].toDouble()
                if (wx.isFinite() && wy.isFinite() &&
                    wx >= clip[0] && wx <= clip[2] && wy >= clip[1] && wy <= clip[3]
                ) {
                    val x = (wx - originX).toFloat()
                    val y = (wy - originY).toFloat()
                    bag.add4(x, y, x, y)
                }
                continue
            }
            var i = off
            val end = off + (n - 1) * 2
            while (i < end) {
                val ax = verts[i].toDouble()
                val ay = verts[i + 1].toDouble()
                val bx = verts[i + 2].toDouble()
                val by = verts[i + 3].toDouble()
                if (ax.isFinite() && ay.isFinite() && bx.isFinite() && by.isFinite() &&
                    clipSegment(ax, ay, bx, by, clip[0], clip[1], clip[2], clip[3], clipped)
                ) {
                    bag.add4(
                        (clipped[0] - originX).toFloat(),
                        (clipped[1] - originY).toFloat(),
                        (clipped[2] - originX).toFloat(),
                        (clipped[3] - originY).toFloat(),
                    )
                }
                i += 2
            }
        }

        val lines = ArrayList<LineChunk>(lineBags.size)
        for ((styleId, bag) in lineBags) {
            if (bag.size == 0) continue
            lines.add(
                LineChunk(
                    styleId = styleId,
                    style = styles[styleId],
                    segments = bag.toArray(),
                    segmentCount = bag.size / 4,
                ),
            )
        }
        lines.sortBy { it.styleId }

        return InkTile(
            key = cellIndex.toLong(),
            originX = originX,
            originY = originY,
            lines = lines.toTypedArray(),
            fills = fillChunks.toTypedArray(),
        )
    }

    /**
     * Liang–Barsky：把世界坐标线段裁到格子矩形里，结果写进 [out]（x0,y0,x1,y1）。
     * 返回 false 表示整段都在格子里看不见。
     */
    private fun clipSegment(
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
        out: DoubleArray,
    ): Boolean {
        val dx = x1 - x0
        val dy = y1 - y0
        var t0 = 0.0
        var t1 = 1.0
        // 四条边：左、右、下、上
        val p = doubleArrayOf(-dx, dx, -dy, dy)
        val q = doubleArrayOf(x0 - minX, maxX - x0, y0 - minY, maxY - y0)
        for (i in 0..3) {
            if (p[i] == 0.0) {
                if (q[i] < 0.0) return false
            } else {
                val r = q[i] / p[i]
                if (p[i] < 0.0) {
                    if (r > t1) return false
                    if (r > t0) t0 = r
                } else {
                    if (r < t0) return false
                    if (r < t1) t1 = r
                }
            }
        }
        out[0] = x0 + t0 * dx
        out[1] = y0 + t0 * dy
        out[2] = x0 + t1 * dx
        out[3] = y0 + t1 * dy
        return true
    }

    private fun buildFill(
        entityIndex: Int,
        hatch: HatchLoops,
        styleId: Int,
        style: Style,
        originX: Double,
        originY: Double,
    ): FillChunk? {
        val verts = FloatBag(64)
        val starts = IntBag(4)
        val counts = IntBag(4)
        for (loop in hatch.loops) {
            if (loop.size < 6) continue
            val start = verts.size / 2
            var i = 0
            while (i + 1 < loop.size) {
                val x = (loop[i] - originX).toFloat()
                val y = (loop[i + 1] - originY).toFloat()
                if (x.isFinite() && y.isFinite()) {
                    verts.add(x)
                    verts.add(y)
                }
                i += 2
            }
            val added = verts.size / 2 - start
            if (added < 3) continue
            starts.add(start)
            counts.add(added)
        }
        if (counts.size == 0) return null
        return FillChunk(
            entityIndex = entityIndex,
            styleId = styleId,
            style = style,
            vertices = verts.toArray(),
            loopStart = starts.toArray(),
            loopCount = counts.toArray(),
        )
    }
}

package com.yangshengzhou.moline.modou

/**
 * 空间索引（对标 ODA 的 `OdSiSpatialIndex`，这里用规整网格而不是 R 树/R+ 树）：
 * 图纸是二维平面，规整桶数组的查询常数比树更小，且天然对齐渲染瓦片——
 * "一个瓦片 = 一个网格格子"，裁剪、构建、缓存三件事共用同一套格子编号。
 *
 * 结构为 CSR（压缩行）：`cellStart[i]..cellStart[i+1]` 是格子 i 的实体下标区间，
 * 构建一次后只读，查询零分配（去重靠版本号戳）。
 */
class SpatialGrid(
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double,
    val cellsX: Int,
    val cellsY: Int,
) {
    init {
        require(cellsX > 0 && cellsY > 0)
    }

    val cellCount: Int get() = cellsX * cellsY

    private var cellStart: IntArray = IntArray(cellCount + 1)
    private var cellIds: IntArray = IntArray(0)
    private var stamps: IntArray = IntArray(0)
    private var stamp: Int = 0

    private val spanX: Double = (maxX - minX).takeIf { it > 0.0 } ?: 1.0
    private val spanY: Double = (maxY - minY).takeIf { it > 0.0 } ?: 1.0

    fun cellX(worldX: Double): Int =
        (((worldX - minX) / spanX) * cellsX).toInt().coerceIn(0, cellsX - 1)

    fun cellY(worldY: Double): Int =
        (((worldY - minY) / spanY) * cellsY).toInt().coerceIn(0, cellsY - 1)

    fun cellIndex(cx: Int, cy: Int): Int = cy * cellsX + cx

    /** 格子 i 的世界矩形 → `[minX, minY, maxX, maxY]`。 */
    fun cellBounds(index: Int, out: DoubleArray) {
        val cx = index % cellsX
        val cy = index / cellsX
        val w = spanX / cellsX
        val h = spanY / cellsY
        out[0] = minX + cx * w
        out[1] = minY + cy * h
        out[2] = out[0] + w
        out[3] = out[1] + h
    }

    /**
     * 构建索引。[count] 个实体，[boundsOf] 返回 `[minX, minY, maxX, maxY]` 或 null（跳过）。
     * 跨越多个格子的实体在每格都登记一次，查询时按版本号去重。
     */
    fun build(count: Int, boundsOf: (Int) -> DoubleArray?) {
        val counts = IntArray(cellCount + 1)
        // 每实体的格区间只算一次：第二遍直接复用，省掉重复的包围盒求值与 cellX/cellY。
        // 跳过的实体记 x0 = -1（合法下标恒 >= 0）。
        val spans = IntArray(count * 4)
        for (i in 0 until count) {
            val at = i * 4
            val b = boundsOf(i)
            if (b == null) {
                spans[at] = -1
                continue
            }
            val x0 = cellX(b[0])
            val x1 = cellX(b[2])
            val y0 = cellY(b[1])
            val y1 = cellY(b[3])
            spans[at] = x0
            spans[at + 1] = x1
            spans[at + 2] = y0
            spans[at + 3] = y1
            for (cy in y0..y1) {
                for (cx in x0..x1) {
                    counts[cellIndex(cx, cy)]++
                }
            }
        }
        var sum = 0
        for (i in 0 until cellCount) {
            cellStart[i] = sum
            sum += counts[i]
        }
        cellStart[cellCount] = sum
        cellIds = IntArray(sum)
        stamps = IntArray(count)
        val cursor = cellStart.copyOf()
        for (i in 0 until count) {
            val at = i * 4
            val x0 = spans[at]
            if (x0 < 0) continue
            val x1 = spans[at + 1]
            val y0 = spans[at + 2]
            val y1 = spans[at + 3]
            for (cy in y0..y1) {
                for (cx in x0..x1) {
                    cellIds[cursor[cellIndex(cx, cy)]++] = i
                }
            }
        }
    }

    /** 某格子的实体区间（只读，勿改）。 */
    fun cellEntityCount(index: Int): Int = cellStart[index + 1] - cellStart[index]

    fun cellEntityAt(index: Int, offset: Int): Int = cellIds[cellStart[index] + offset]

    /** 查询世界矩形覆盖到的实体下标（去重，写入 [out]，会先清空）。 */
    fun query(qMinX: Double, qMinY: Double, qMaxX: Double, qMaxY: Double, out: IntBag) {
        out.clear()
        val x0 = cellX(qMinX)
        val x1 = cellX(qMaxX)
        val y0 = cellY(qMinY)
        val y1 = cellY(qMaxY)
        if (++stamp == Int.MAX_VALUE) {
            stamps.fill(0)
            stamp = 1
        }
        for (cy in y0..y1) {
            for (cx in x0..x1) {
                val idx = cellIndex(cx, cy)
                val start = cellStart[idx]
                val end = cellStart[idx + 1]
                for (p in start until end) {
                    val id = cellIds[p]
                    if (stamps[id] != stamp) {
                        stamps[id] = stamp
                        out.add(id)
                    }
                }
            }
        }
    }
}

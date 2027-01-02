package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.HatchLoops
import java.util.BitSet
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * 场景（对标 ODA 的 `OdGsModel` + `OdGsCache` 两层）：
 * 持有"几何 → 显示列表"的转换、空间索引、显示列表缓存，以及**渐进构建队列**。
 *
 * 渲染端每帧只做两件事：取可见格子 → 画已就绪的瓦片；没就绪的格子交给 [pump]
 * 用有限时间片补建。打开大图时先出轮廓、再逐格变清晰，而不是白屏等全量重建。
 *
 * 为了"性能最好"，这一层有三件硬优化：
 * 1. **并行构建**：格子之间互不依赖，按 CPU 核数并行向量化，首屏时间近似除以并行度；
 * 2. **增量失效**：图层开关只重建"含该图层实体"的格子，其余瓦片原样留在砚池里；
 * 3. **样式缓存**：每个实体只解析一次 ACI/线型，跨格子复用（实体通常横跨多格）。
 */
class ModouScene(
    val model: DrawingModel,
    styleSource: ModouStyleSource = PlainStyleSource,
    val cellsPerSide: Int = 24,
    val pool: InkPool = InkPool(),
    /** 并行构建线程数；<=0 表示按 CPU 核数自动取（核数-1，上限 4）。 */
    parallelism: Int = 0,
) {
    private val styleSource: ModouStyleSource = styleSource
    val styles = StylePool()

    private val boundsMinX: Double
    private val boundsMinY: Double
    private val boundsMaxX: Double
    private val boundsMaxY: Double

    val grid: SpatialGrid

    private val hatchLookup: Map<Int, HatchLoops> =
        model.geometry.hatchLoops.associateBy { it.entityIndex }

    /** 实体 → 样式 id 缓存（-1 = 未解析）。写入幂等，故并行构建时无锁。 */
    private val entityStyle: IntArray = IntArray(model.geometry.entityCount) { -1 }

    val parallelism: Int = if (parallelism > 0) {
        parallelism
    } else {
        (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
    }

    private var builder: ExecutorService? = null

    /**
     * UI 线程（图层显隐、换底色）与渲染线程共用的状态锁。
     * 队列 / 在途表 / 瓦池 / 空格标记都在两条线程上被读写，不加锁会 CME 或队列错乱。
     */
    private val stateLock = Any()

    /** 在途构建任务（异步提交，渲染线程绝不在它上面等待）。 */
    private class InFlight(val cell: Int, val future: Future<InkTile>)
    private val inFlight = ArrayList<InFlight>(8)

    /** 内容版本号：瓦片落地/失效时自增。渲染端据此判断"批次要不要重建"。 */
    private var rev: Int = 0

    val revision: Int get() = rev

    /** 瓦片对象身份代次：图层显隐/整体失效后旧 InkTile 被替换，渲染端据此丢弃旧 VBO 缓存。 */
    private var epochCount: Int = 0

    val epoch: Int get() = epochCount

    /** 待构建格子（每帧按"离视口中心由近到远"重排） */
    private val queue = ArrayList<Int>(256)

    /** 已在队列里的格子标记：避免同一格被重复入队、重复构建。 */
    private val queued = BitSet(gridCellCountGuard())

    /** 已知没有任何可见内容的格子：不建瓦片、不进砚池。 */
    private val emptyCells = BitSet(gridCellCountGuard())

    private var prepValid = false
    private var prepX0 = 0
    private var prepX1 = 0
    private var prepY0 = 0
    private var prepY1 = 0

    /** 隐藏图层集合：变化时只失效受影响格子。 */
    var hiddenLayers: Set<Int> = emptySet()
        private set

    var builtTiles: Int = 0
        private set
    var builtSegments: Long = 0L
        private set
    var buildMillis: Long = 0L
        private set

    /** 增量失效累计移除的瓦片数，用于验证"没白重建"。 */
    var invalidatedTiles: Int = 0
        private set

    init {
        val b = model.bounds
        val useDeclared = !b.isEmpty
        val geometry = model.geometry
        // 声明范围（DWG 头里的 EXTMIN/EXTMAX）经常和真实内容对不上，有的图右边偏出几百毫米，
        // 直接用它会"适应全图"后右边被切掉。这里再扫一遍实体范围取并集。
        var cMinX = Double.MAX_VALUE
        var cMinY = Double.MAX_VALUE
        var cMaxX = -Double.MAX_VALUE
        var cMaxY = -Double.MAX_VALUE
        for (i in 0 until geometry.entityCount) {
            val eb = geometry.boundsOf(i)
            if (eb.isEmpty) continue
            if (eb.minX < cMinX) cMinX = eb.minX.toDouble()
            if (eb.minY < cMinY) cMinY = eb.minY.toDouble()
            if (eb.maxX > cMaxX) cMaxX = eb.maxX.toDouble()
            if (eb.maxY > cMaxY) cMaxY = eb.maxY.toDouble()
        }
        val hasContent = cMinX <= cMaxX && cMinY <= cMaxY
        var fitMinX = if (useDeclared) b.minX.toDouble() else if (hasContent) cMinX else -1000.0
        var fitMinY = if (useDeclared) b.minY.toDouble() else if (hasContent) cMinY else -1000.0
        var fitMaxX = if (useDeclared) b.maxX.toDouble() else if (hasContent) cMaxX else 1000.0
        var fitMaxY = if (useDeclared) b.maxY.toDouble() else if (hasContent) cMaxY else 1000.0
        if (hasContent) {
            // 图纸里常有过界的杂线（注引线、图签残留、误粘贴的远点）。canteen 里就有跑到 x=713245 的
            // 三根竖线，声明范围和实体范围都被它撑大，结果"适应全图"后正图只占左半边。
            // 做法：按实体包围盒中心做 512 格直方图，取覆盖 99.5% 实体的区间当作有效范围。
            val spanX = (cMaxX - cMinX).coerceAtLeast(1e-6)
            val spanY = (cMaxY - cMinY).coerceAtLeast(1e-6)
            val bins = 512
            val histX = IntArray(bins)
            val histY = IntArray(bins)
            var counted = 0
            for (i in 0 until geometry.entityCount) {
                val eb = geometry.boundsOf(i)
                if (eb.isEmpty) continue
                val cx = (eb.minX.toDouble() + eb.maxX.toDouble()) * 0.5
                val cy = (eb.minY.toDouble() + eb.maxY.toDouble()) * 0.5
                val ix = (((cx - cMinX) / spanX) * (bins - 1)).toInt().coerceIn(0, bins - 1)
                val iy = (((cy - cMinY) / spanY) * (bins - 1)).toInt().coerceIn(0, bins - 1)
                histX[ix]++
                histY[iy]++
                counted++
            }
            if (counted > 0) {
                val cut = (counted * 0.002f).toInt().coerceAtLeast(2)
                var lo = 0
                var acc = 0
                while (lo < bins - 1 && acc + histX[lo] < cut) {
                    acc += histX[lo]
                    lo++
                }
                var hi = bins - 1
                acc = 0
                while (hi > 0 && acc + histX[hi] < cut) {
                    acc += histX[hi]
                    hi--
                }
                val loY = run {
                    var i = 0
                    var a = 0
                    while (i < bins - 1 && a + histY[i] < cut) {
                        a += histY[i]
                        i++
                    }
                    i
                }
                val hiY = run {
                    var i = bins - 1
                    var a = 0
                    while (i > 0 && a + histY[i] < cut) {
                        a += histY[i]
                        i--
                    }
                    i
                }
                val rx0 = cMinX + spanX * (lo / bins.toDouble()) - spanX / bins
                val rx1 = cMinX + spanX * ((hi + 1) / bins.toDouble()) + spanX / bins
                val ry0 = cMinY + spanY * (loY / bins.toDouble()) - spanY / bins
                val ry1 = cMinY + spanY * ((hiY + 1) / bins.toDouble()) + spanY / bins
                if (rx1 > rx0 && ry1 > ry0) {
                    fitMinX = rx0
                    fitMaxX = rx1
                    fitMinY = ry0
                    fitMaxY = ry1
                }
            }
        }
        boundsMinX = fitMinX
        boundsMinY = fitMinY
        boundsMaxX = fitMaxX
        boundsMaxY = fitMaxY
        grid = SpatialGrid(
            minX = boundsMinX,
            minY = boundsMinY,
            maxX = boundsMaxX,
            maxY = boundsMaxY,
            cellsX = cellsPerSide,
            cellsY = cellsPerSide,
        )
        grid.build(geometry.entityCount) { i ->
            val eb = geometry.boundsOf(i)
            if (eb.isEmpty) null else doubleArrayOf(
                // 网格索引用夹取后的范围，避免离群实体把图钉死在最边上那一格
                eb.minX.toDouble().coerceIn(boundsMinX, boundsMaxX),
                eb.minY.toDouble().coerceIn(boundsMinY, boundsMaxY),
                eb.maxX.toDouble().coerceIn(boundsMinX, boundsMaxX),
                eb.maxY.toDouble().coerceIn(boundsMinY, boundsMaxY),
            )
        }
    }

    private fun gridCellCountGuard(): Int = cellsPerSide * cellsPerSide

    val bounds: DoubleArray
        get() = doubleArrayOf(boundsMinX, boundsMinY, boundsMaxX, boundsMaxY)

    /** 收集与视口相交的格子（用于渲染）。 */
    fun visibleCells(rect: DoubleArray, out: IntBag) {
        out.clear()
        val x0 = grid.cellX(rect[0].coerceAtMost(rect[2]))
        val x1 = grid.cellX(rect[2].coerceAtLeast(rect[0]))
        val y0 = grid.cellY(rect[1].coerceAtMost(rect[3]))
        val y1 = grid.cellY(rect[3].coerceAtLeast(rect[1]))
        for (cy in y0..y1) {
            for (cx in x0..x1) {
                out.add(grid.cellIndex(cx, cy))
            }
        }
    }

    /**
     * 为当前视口准备构建队列：可见格子 + 外扩一圈（预取，拖动时不至于每次都是生格子），
     * 按到视口中心的距离排序；已在缓存里的格子跳过。
     *
     * 可见格子范围没变时直接返回：拖动时中心每帧都在变，不能每帧都清空并重排 500 个格子；
     * 范围真正跨格时再按当时的中心重排一次。
     */
    fun prepare(rect: DoubleArray, centerX: Double, centerY: Double): Unit = synchronized(stateLock) {
        val x0 = grid.cellX(rect[0]).coerceAtLeast(0)
        val x1 = grid.cellX(rect[2]).coerceAtMost(grid.cellsX - 1)
        val y0 = grid.cellY(rect[1]).coerceAtLeast(0)
        val y1 = grid.cellY(rect[3]).coerceAtMost(grid.cellsY - 1)
        if (prepValid && x0 == prepX0 && x1 == prepX1 && y0 == prepY0 && y1 == prepY1) {
            return
        }
        prepValid = true
        prepX0 = x0
        prepX1 = x1
        prepY0 = y0
        prepY1 = y1

        queue.clear()
        queued.clear()
        // 在途格子不能因为重排被重新入队：否则同一格会被并行构建两次，白耗 CPU 和显存
        for (job in inFlight) queued.set(job.cell)
        val prefetchX0 = (x0 - 1).coerceAtLeast(0)
        val prefetchX1 = (x1 + 1).coerceAtMost(grid.cellsX - 1)
        val prefetchY0 = (y0 - 1).coerceAtLeast(0)
        val prefetchY1 = (y1 + 1).coerceAtMost(grid.cellsY - 1)
        for (cy in prefetchY0..prefetchY1) {
            for (cx in prefetchX0..prefetchX1) {
                val idx = grid.cellIndex(cx, cy)
                if (!emptyCells.get(idx) && !pool.contains(idx.toLong()) && !queued.get(idx)) {
                    queued.set(idx)
                    queue.add(idx)
                }
            }
        }
        if (queue.size > 1) {
            val rectScratch = DoubleArray(4)
            queue.sortBy { distanceSq(it, centerX, centerY, rectScratch) }
        }
    }

    private fun distanceSq(
        cellIndex: Int,
        centerX: Double,
        centerY: Double,
        scratch: DoubleArray,
    ): Double {
        grid.cellBounds(cellIndex, scratch)
        val dx = (scratch[0] + scratch[2]) * 0.5 - centerX
        val dy = (scratch[1] + scratch[3]) * 0.5 - centerY
        return dx * dx + dy * dy
    }

    private fun pop(): Int = queue.removeAt(0)

    private fun commit(tile: InkTile) {
        // 出队后 queued 标记保留到瓦片落地：否则在途期间 prepare 会把它当"未入队"再排一次，
        // 同一格被并行重复构建，拖动时白白多耗 CPU 和显存。
        val key = tile.key.toInt()
        queued.clear(key)
        // 空格子不占砚池：只记一个标记，后续 prepare 直接跳过；
        // 否则 40 个实体的图纸也会在池里塞满 576 个空瓦片（既有实现的浪费点）。
        if (tile.segmentCount == 0 && tile.fills.isEmpty()) {
            emptyCells.set(key)
            return
        }
        pool.put(tile)
        builtTiles++
        builtSegments += tile.segmentCount
        rev++
    }

    private fun executor(): ExecutorService {
        builder?.let { return it }
        val ex = Executors.newFixedThreadPool(parallelism) { r ->
            Thread(r, "Modou-Build").also { it.isDaemon = true }
        }
        builder = ex
        return ex
    }

    /**
     * 用给定的时间片构建瓦片，返回本次建成的瓦片数。
     * 至少建一个（否则时间片小于单瓦片耗时会永久卡住），再按预算继续；
     * 多核时按批并行，帧时间近似 = 单格耗时而不是 单格耗时 × 格数。
     */
    fun pump(budgetMillis: Long): Int {
        if (queue.isEmpty()) return 0
        val start = System.nanoTime()
        val deadline = start + budgetMillis * 1_000_000L
        var built = 0

        if (parallelism <= 1 || queue.size < 2) {
            while (queue.isNotEmpty()) {
                commit(buildTile(pop()))
                built++
                if (System.nanoTime() >= deadline) break
            }
        } else {
            val ex = executor()
            val batch = ArrayList<Int>(parallelism)
            val futures = ArrayList<Future<InkTile>>(parallelism)
            while (queue.isNotEmpty()) {
                batch.clear()
                val take = minOf(parallelism, queue.size)
                for (k in 0 until take) batch.add(pop())
                futures.clear()
                for (cell in batch) {
                    futures.add(ex.submit(Callable { buildTile(cell) }))
                }
                for (f in futures) {
                    val tile = try {
                        f.get()
                    } catch (t: Throwable) {
                        // 吞掉异常会让"这块不显示"变成无缘由的黑洞，必须留痕
                        android.util.Log.w("Modou", "瓦片构建失败", t)
                        null
                    }
                    if (tile != null) {
                        commit(tile)
                        built++
                    }
                }
                if (System.nanoTime() >= deadline) break
            }
        }
        buildMillis += (System.nanoTime() - start) / 1_000_000L
        return built
    }

    /**
     * 非阻塞版本：只**提交**构建任务，下一帧再来收成果。
     *
     * 渲染线程绝对不能等并行线程：旧实现用 `Future.get()` 在渲染线程同步等整批，
     * 一个大格子（上千实体）就能把这一帧按在地上几毫秒，表现为拖动时一顿一顿。
     * 现在帧时间只取决于"提交 + 拷贝已完成瓦片"，与格子复杂度无关。
     */
    fun pumpAsync(budgetMillis: Long, maxInFlight: Int = parallelism * 2): Int = synchronized(stateLock) {
        var built = 0
        // 1) 收回已完工的瓦片（全部 isDone，绝不阻塞）
        if (inFlight.isNotEmpty()) {
            var i = 0
            while (i < inFlight.size) {
                val job = inFlight[i]
                if (!job.future.isDone) {
                    i++
                    continue
                }
                inFlight.removeAt(i)
                try {
                    commit(job.future.get())
                    built++
                } catch (t: Throwable) {
                    queued.clear(job.cell)
                    android.util.Log.w("Modou", "瓦片构建失败", t)
                }
            }
        }
        if (queue.isEmpty()) return built

        // 2) 提交新任务，直到在途数到上限或用完时间片
        if (parallelism <= 1) {
            val start = System.nanoTime()
            val deadline = start + budgetMillis * 1_000_000L
            while (queue.isNotEmpty()) {
                commit(buildTile(pop()))
                built++
                if (System.nanoTime() >= deadline) break
            }
            buildMillis += (System.nanoTime() - start) / 1_000_000L
            return built
        }
        val ex = executor()
        val start = System.nanoTime()
        val deadline = start + budgetMillis * 1_000_000L
        while (queue.isNotEmpty() && inFlight.size < maxInFlight) {
            val cell = pop()
            inFlight.add(InFlight(cell, ex.submit(Callable { buildTile(cell) })))
            if (System.nanoTime() >= deadline) break
        }
        buildMillis += (System.nanoTime() - start) / 1_000_000L
        return built
    }

    private fun buildTile(cellIndex: Int): InkTile {
        // 每次构建自带裁剪盒：并行构建时不能共用可变的共享数组。
        val rect = DoubleArray(4)
        grid.cellBounds(cellIndex, rect)
        return InkBuilder.buildTile(
            model = model,
            grid = grid,
            cellIndex = cellIndex,
            originX = rect[0],
            originY = rect[1],
            styles = styles,
            styleIdOf = ::styleIdOf,
            hatchLookup = hatchLookup,
            hiddenLayers = hiddenLayers,
        )
    }

    /** 实体样式解析（幂等，可并发调用）：ACI/真彩/线宽/线型只算一次。 */
    private fun styleIdOf(entity: Int): Int {
        val cached = entityStyle[entity]
        if (cached >= 0) return cached
        val dash = styleSource.dashOf(entity)
        val id = styles.intern(
            Style(
                argb = styleSource.colorOf(entity),
                widthWorld = styleSource.widthWorldOf(entity),
                dashOnWorld = dash?.getOrNull(0) ?: 0f,
                dashOffWorld = dash?.getOrNull(1) ?: 0f,
            ),
        )
        entityStyle[entity] = id
        return id
    }

    /**
     * 切换图层可见性：**只**失效含"变化图层"实体的格子，其余瓦片继续复用。
     * 隐藏一层不再意味着整图重建——这是老链路最疼的一刀。
     */
    fun setHiddenLayers(hidden: Set<Int>): Unit = synchronized(stateLock) {
        if (hidden == hiddenLayers) return
        val changed = HashSet<Int>(hidden.size + hiddenLayers.size)
        for (l in hidden) if (l !in hiddenLayers) changed.add(l)
        for (l in hiddenLayers) if (l !in hidden) changed.add(l)
        hiddenLayers = hidden
        invalidateLayers(changed)
    }

    /** 让指定图层上的实体所在格子失效（重进视口时按新状态重建）。 */
    fun invalidateLayers(layers: Set<Int>): Unit = synchronized(stateLock) {
        if (layers.isEmpty()) return
        val geometry = model.geometry
        val n = geometry.entityCount
        val cells = IntBag(64)
        for (e in 0 until n) {
            if (geometry.layerIds[e] !in layers) continue
            val b = geometry.boundsOf(e)
            if (b.isEmpty) continue
            collectCells(b.minX.toDouble(), b.minY.toDouble(), b.maxX.toDouble(), b.maxY.toDouble(), cells)
            for (i in 0 until cells.size) {
                emptyCells.clear(cells.data[i])
                if (pool.remove(cells.data[i].toLong())) invalidatedTiles++
            }
        }
        dropInFlight()
        prepValid = false
        epochCount++
    }

    /** 在途瓦片是按旧状态建的，落地会画出不该看到的实体：丢弃重建。 */
    private fun dropInFlight() {
        for (job in inFlight) job.future.cancel(false)
        inFlight.clear()
        rev++
    }

    private fun collectCells(minX: Double, minY: Double, maxX: Double, maxY: Double, out: IntBag) {
        out.clear()
        val x0 = grid.cellX(minX)
        val x1 = grid.cellX(maxX)
        val y0 = grid.cellY(minY)
        val y1 = grid.cellY(maxY)
        for (cy in y0..y1) {
            for (cx in x0..x1) out.add(grid.cellIndex(cx, cy))
        }
    }

    fun tile(cellIndex: Int): InkTile? = synchronized(stateLock) { pool.get(cellIndex.toLong()) }

    /** 是否还有排队/在途的瓦片（渲染线程据此决定是否继续出帧）。 */
    val hasPending: Boolean get() = synchronized(stateLock) { queue.isNotEmpty() || inFlight.isNotEmpty() }

    val pendingCount: Int get() = synchronized(stateLock) { queue.size + inFlight.size }

    /** 样式/数据大改后整体失效（换底色、换线宽开关这类全图变更）。 */
    fun invalidate(): Unit = synchronized(stateLock) {
        pool.clear()
        queue.clear()
        queued.clear()
        inFlight.clear()
        emptyCells.clear()
        prepValid = false
        builtTiles = 0
        builtSegments = 0L
        buildMillis = 0L
        entityStyle.fill(-1)
        rev++
        epochCount++
    }

    /** 释放并行构建线程（换图或视图销毁时调用）。之后不应再 pump。 */
    fun close(): Unit = synchronized(stateLock) {
        for (job in inFlight) job.future.cancel(true)
        inFlight.clear()
        builder?.shutdownNow()
        builder = null
    }

    /** 已就绪瓦片占可见格子的比例，供 UI 显示"渲染中"或调试指标。 */
    fun readyRatio(rect: DoubleArray): Float = synchronized(stateLock) {
        val cells = IntBag(64)
        visibleCells(rect, cells)
        if (cells.size == 0) return 1f
        var ready = 0
        for (i in 0 until cells.size) {
            val cell = cells.data[i]
            // 空格子也是"已就绪"：它本来就没有东西要画
            if (pool.contains(cell.toLong()) || emptyCells.get(cell)) ready++
        }
        return ready.toFloat() / cells.size
    }
}

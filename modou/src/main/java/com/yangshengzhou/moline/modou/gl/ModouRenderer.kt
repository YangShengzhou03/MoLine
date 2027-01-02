package com.yangshengzhou.moline.modou.gl

import android.opengl.GLES30
import com.yangshengzhou.moline.modou.ModouCamera
import com.yangshengzhou.moline.modou.ModouScene
import com.yangshengzhou.moline.modou.SpatialGrid
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Modou 的 GPU 端（对标 ODA 的 `OdGsBaseVectorizer` + 设备层）。
 *
 * 架构上只做一件事：**把"当前可见格子的显示列表"按瓦片缓存成实例 VBO，一帧画完所有可见瓦片**，
 * 缩放/平移只改 uniform、不重建几何、不上传顶点。
 *
 * 四个关键的"顺滑"设计：
 * 1. **按瓦片缓存 VBO**：新到位一片瓦片只写自己那一小块，老瓦片一个字节都不动；
 *    实测比"整帧一个 VBO 每次全量重传"省掉大图纸拖动时的主要开销；
 * 2. **视图矩阵化**：实例里只存"相对瓦片原点的世界坐标"，瓦片在屏幕上的位置由每瓦片
 *    uniform `uTileOff` 传（CPU 用 double 算好）；缩放/平移期间零重建、零上传、无精度漂移；
 * 3. **线段在着色器里扩成四边形**（instanced），线宽/虚线按当前缩放在 GPU 侧换算；
 * 4. **填充用 stencil 奇偶翻转**，顶点同样存相对瓦片原点的世界坐标，缩放/平移只换 uniform。
 */
internal class ModouRenderer {

    private var lineProgram = 0
    private var fillProgram = 0
    private var gridProgram = 0

    private var uLineScale = 0
    private var uLineTileOff = 0
    private var uLineView = 0
    private var uLineMinWidth = 0

    private var uFillScale = 0
    private var uFillTileOff = 0
    private var uFillView = 0
    private var uFillColor = 0

    private var uGridOrigin = 0
    private var uGridScale = 0
    private var uGridSpacing = 0
    private var uGridView = 0
    private var uGridColor = 0

    /** 平台 quad（属性 0，四个角），静态不变。 */
    private var cornerVbo = 0
    private var cornerVao = 0

    /** 工作区网格全屏 quad。 */
    private var gridVbo = 0
    private var gridVao = 0

    /** 是否绘制工作区网格（设置项「网格线」）。 */
    @Volatile
    var gridVisible: Boolean = false

    /**
     * 线段合批：**按瓦片一块 VBO/VAO**。
     *
     * 以前是"整帧一个 VBO"：每到位一片新瓦片就要把全部顶点（36MB / 69 万实例）重写重传，
     * 在软件 GL 上单次 ≈180ms，是拖动掉帧的根源。改成按瓦片缓存后，新瓦片只写自己那一小块，
     * 老瓦片一个字节都不动；draw call 数量与原来一致（本来就按瓦片摊开）。
     */
    private class TileBuf(
        val tile: com.yangshengzhou.moline.modou.InkTile,
        val vbo: Int,
        val vao: Int,
        val instances: Int,
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double,
    ) {
        fun release() {
            if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        }
    }

    private val tileDraws = ArrayList<TileBuf>(512)
    private val tileBufByTile = HashMap<com.yangshengzhou.moline.modou.InkTile, TileBuf>(512)
    private var tileGpuBytes = 0L
    private var lineInstances = 0

    /** 填充合批：扇形几何一个 VBO，按实体分组走 stencil。 */
    private var fillVbo = 0
    private var fillVboBytes = 0
    private val fillGroups = ArrayList<FillGroupInfo>(64)
    private val fillPieces = ArrayList<FillPiece>(64)
    private val pieceOrder = Comparator<FillPiece> { a, b ->
        val ea = a.chunk.entityIndex
        val eb = b.chunk.entityIndex
        if (ea != eb) ea.compareTo(eb) else a.chunk.styleId.compareTo(b.chunk.styleId)
    }

    private var lineData = FloatArray(0)
    private var fillVerts = FloatArray(0)
    private var fillNative: FloatBuffer? = null

    // ---- 批次有效性 ----
    private var batchScene: ModouScene? = null
    private var batchRevision = Int.MIN_VALUE
    private var batchEpoch = Int.MIN_VALUE
    private var batchCellX0 = 0
    private var batchCellX1 = -1
    private var batchCellY0 = 0
    private var batchCellY1 = -1
    private var batchDirty = true

    var gpuBytes: Long = 0L
        private set

    var backgroundColor: Int = 0xFFFFFFFF.toInt()

    /** 最小线宽（物理像素）：发丝线在高密度屏上不能真的只有 1px，否则整张图像"褪色"。 */
    var minStrokePx: Float = 1f

    /** 本帧提交的 draw call 数（调试/压测用）。 */
    var frameDrawCalls: Int = 0
        private set

    /** 本帧重建批次耗时（ms），0 表示命中缓存（拖动/缩放时的目标状态）。 */
    var frameBatchMillis: Float = 0f
        private set

    /** 还有瓦片没建完（帧预算把建 VBO 摊到了多帧），渲染线程据此不挂起。 */
    @Volatile
    var batchIncomplete: Boolean = false
        private set

    /** 一片可见瓦片的线段构建任务。 */
    private class LineJob(
        val tile: com.yangshengzhou.moline.modou.InkTile,
        val segCount: Int,
    )

    private val lineJobs = ArrayList<LineJob>(512)
    private var lastBatchNanos = 0L

    private fun writeTileLines(job: LineJob) {
        var p = 0
        val lines = job.tile.lines
        for (ci in lines.indices) {
            val c = lines[ci]
            val style = c.style
            val r = ((style.argb ushr 16) and 0xFF) / 255f
            val g = ((style.argb ushr 8) and 0xFF) / 255f
            val b = (style.argb and 0xFF) / 255f
            val a = ((style.argb ushr 24) and 0xFF) / 255f
            val dashOn = if (style.dashed) style.dashOnWorld else 0f
            val dashOff = if (style.dashed) style.dashOffWorld else 0f
            val width = style.widthWorld
            val seg = c.segments
            for (si in 0 until c.segmentCount) {
                val o = si * 4
                lineData[p] = seg[o]
                lineData[p + 1] = seg[o + 1]
                lineData[p + 2] = seg[o + 2]
                lineData[p + 3] = seg[o + 3]
                lineData[p + 4] = r
                lineData[p + 5] = g
                lineData[p + 6] = b
                lineData[p + 7] = a
                lineData[p + 8] = dashOn
                lineData[p + 9] = dashOff
                lineData[p + 10] = width
                p += LINE_STRIDE
            }
        }
    }

    private val rectScratch = DoubleArray(4)
    private val cellScratch = DoubleArray(4)

    fun onSurfaceCreated() {
        lineProgram = linkProgram(LINE_VS, LINE_FS)
        fillProgram = linkProgram(FILL_VS, FILL_FS)
        gridProgram = linkProgram(GRID_VS, GRID_FS)
        uLineScale = GLES30.glGetUniformLocation(lineProgram, "uScale")
        uLineTileOff = GLES30.glGetUniformLocation(lineProgram, "uTileOff")
        uLineView = GLES30.glGetUniformLocation(lineProgram, "uView")
        uLineMinWidth = GLES30.glGetUniformLocation(lineProgram, "uMinWidth")
        uFillScale = GLES30.glGetUniformLocation(fillProgram, "uScale")
        uFillTileOff = GLES30.glGetUniformLocation(fillProgram, "uTileOff")
        uFillView = GLES30.glGetUniformLocation(fillProgram, "uView")
        uFillColor = GLES30.glGetUniformLocation(fillProgram, "uColor")
        uGridOrigin = GLES30.glGetUniformLocation(gridProgram, "uOrigin")
        uGridScale = GLES30.glGetUniformLocation(gridProgram, "uScale")
        uGridSpacing = GLES30.glGetUniformLocation(gridProgram, "uSpacing")
        uGridView = GLES30.glGetUniformLocation(gridProgram, "uView")
        uGridColor = GLES30.glGetUniformLocation(gridProgram, "uColor")

        val gvbo = IntArray(1)
        GLES30.glGenBuffers(1, gvbo, 0)
        gridVbo = gvbo[0]
        val gvao = IntArray(1)
        GLES30.glGenVertexArrays(1, gvao, 0)
        gridVao = gvao[0]
        GLES30.glBindVertexArray(gridVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
        val gridQuad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            gridQuad.size * 4,
            nativeOf(gridQuad),
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)

        val vbo = IntArray(1)
        GLES30.glGenBuffers(1, vbo, 0)
        cornerVbo = vbo[0]

        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        cornerVao = vao[0]
        GLES30.glBindVertexArray(cornerVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cornerVbo)
        val corners = floatArrayOf(
            0f, -1f,
            0f, 1f,
            1f, -1f,
            1f, 1f,
        )
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            corners.size * 4,
            nativeOf(corners),
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glBindVertexArray(0)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        batchDirty = true
        batchRevision = Int.MIN_VALUE
        batchEpoch = Int.MIN_VALUE
    }

    fun drawFrame(scene: ModouScene?, camera: ModouCamera) {
        val w = camera.viewWidth
        val h = camera.viewHeight
        if (w <= 0f || h <= 0f) return
        val vw = w.toInt().coerceAtLeast(1)
        val vh = h.toInt().coerceAtLeast(1)
        GLES30.glViewport(0, 0, vw, vh)
        val bg = backgroundColor
        GLES30.glClearColor(
            ((bg ushr 16) and 0xFF) / 255f,
            ((bg ushr 8) and 0xFF) / 255f,
            (bg and 0xFF) / 255f,
            1f,
        )
        GLES30.glStencilMask(0xFF)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT)
        frameDrawCalls = 0
        frameBatchMillis = 0f
        if (scene == null) return

        drawGrid(camera)

        val rect = rectScratch
        camera.visibleRect(rect)
        val needRebuild = batchDirty || batchScene !== scene || batchRevision != scene.revision ||
            batchEpoch != scene.epoch || !batchCovers(rect, camera)
        if (needRebuild) {
            // 渐进加载期间合并重建：每到位一片瓦片就全量重建一次会把主线程/GL 线程拖到 4~8fps。
            // 视口没变时把重建节流到 160ms 一次；场景彻底稳定（不再有排队瓦片）的那一帧立刻重建。
            val now = System.nanoTime()
            val viewChanged = batchDirty || batchScene !== scene || !batchCovers(rect, camera)
            val throttle = !viewChanged && scene.hasPending && lineInstances > 0 &&
                now - lastBatchNanos < REBUILD_MIN_INTERVAL_NANOS
            if (!throttle) {
                val tb = System.nanoTime()
                rebuildBatch(scene, rect)
                lastBatchNanos = System.nanoTime()
                frameBatchMillis = (lastBatchNanos - tb) / 1_000_000f
            } else {
                frameBatchMillis = 0f
            }
        }
        if (lineInstances <= 0 && fillGroups.isEmpty()) return

        val scale = camera.scale
        val s = scale.toFloat()

        // Pass 1：填充（stencil 奇偶），Pass 2：线。填充永远在线下。
        if (fillGroups.isNotEmpty()) {
            GLES30.glUseProgram(fillProgram)
            GLES30.glUniform2f(uFillScale, s, s)
            GLES30.glUniform2f(uFillView, w, h)
            drawFills(camera)
        }
        if (lineInstances > 0) {
            GLES30.glUseProgram(lineProgram)
            GLES30.glUniform2f(uLineScale, s, s)
            GLES30.glUniform2f(uLineView, w, h)
            GLES30.glUniform1f(uLineMinWidth, minStrokePx)
            val scaleD = camera.scale
            for (b in tileDraws) {
                if (b.instances <= 0) continue
                // 视口外的瓦片（批次外扩的一格、或刚拖出屏幕的老瓦片）不提交
                if (b.maxX < rect[0] || b.minX > rect[2] || b.maxY < rect[1] || b.minY > rect[3]) continue
                val offX = ((b.tile.originX - camera.originX) * scaleD).toFloat()
                val offY = ((camera.originY - b.tile.originY) * scaleD).toFloat()
                GLES30.glUniform2f(uLineTileOff, offX, offY)
                GLES30.glBindVertexArray(b.vao)
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, b.instances)
                frameDrawCalls++
            }
        }
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(0)
    }

    /** 工作区网格：全屏 shader 按相机与自适应间距画 1px 参考线（随底色调反色，淡且不抢眼）。 */
    private fun drawGrid(camera: ModouCamera) {
        if (!gridVisible) return
        val scale = camera.scale
        if (scale <= 0.0 || !scale.isFinite()) return
        // 目标线距约 64px，取 1/2/5×10ⁿ 让间距随缩放平滑变化
        val raw = 64.0 / scale
        if (!raw.isFinite() || raw <= 0.0) return
        val base = Math.pow(10.0, Math.floor(Math.log10(raw)))
        val m = raw / base
        val nice = if (m <= 1.0) 1.0 else if (m <= 2.0) 2.0 else if (m <= 5.0) 5.0 else 10.0
        val spacing = (nice * base).toFloat()
        val bg = backgroundColor
        val lum = (0.299f * ((bg ushr 16) and 0xFF) +
            0.587f * ((bg ushr 8) and 0xFF) +
            0.114f * (bg and 0xFF)) / 255f
        GLES30.glUseProgram(gridProgram)
        GLES30.glUniform2f(uGridOrigin, camera.originX.toFloat(), camera.originY.toFloat())
        GLES30.glUniform2f(uGridView, camera.viewWidth, camera.viewHeight)
        GLES30.glUniform1f(uGridScale, scale.toFloat())
        GLES30.glUniform1f(uGridSpacing, spacing)
        if (lum < 0.5f) GLES30.glUniform4f(uGridColor, 1f, 1f, 1f, 0.18f)
        else GLES30.glUniform4f(uGridColor, 0.10f, 0.10f, 0.10f, 0.14f)
        GLES30.glBindVertexArray(gridVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(0)
        frameDrawCalls++
    }

    /** 已建批次是否覆盖当前视口所需格子（覆盖则平移/缩放只需换 uniform）。 */
    private fun batchCovers(rect: DoubleArray, camera: ModouCamera): Boolean {
        if (batchCellX1 < batchCellX0) return false
        val grid = gridOf ?: return false
        camera.visibleRect(rect)
        val x0 = grid.cellX(rect[0].coerceAtMost(rect[2]))
        val x1 = grid.cellX(rect[2].coerceAtLeast(rect[0]))
        val y0 = grid.cellY(rect[1].coerceAtMost(rect[3]))
        val y1 = grid.cellY(rect[3].coerceAtLeast(rect[1]))
        return x0 >= batchCellX0 && x1 <= batchCellX1 && y0 >= batchCellY0 && y1 <= batchCellY1
    }

    private var gridOf: com.yangshengzhou.moline.modou.SpatialGrid? = null

    /**
     * 重建批次：把"覆盖当前视口 + 各方向外扩一格"的可见瓦片合并成一份几何。
     * 几何存世界坐标（相对瓦片原点），缩放/平移只换 uniform，不重算填充顶点。
     */
    private fun rebuildBatch(scene: ModouScene, rect: DoubleArray) {
        gridOf = scene.grid
        val grid = scene.grid
        val cx0 = (grid.cellX(rect[0].coerceAtMost(rect[2])) - 1).coerceAtLeast(0)
        val cx1 = (grid.cellX(rect[2].coerceAtLeast(rect[0])) + 1).coerceAtMost(grid.cellsX - 1)
        val cy0 = (grid.cellY(rect[1].coerceAtMost(rect[3])) - 1).coerceAtLeast(0)
        val cy1 = (grid.cellY(rect[3].coerceAtLeast(rect[1])) + 1).coerceAtMost(grid.cellsY - 1)

        batchCellX0 = cx0
        batchCellX1 = cx1
        batchCellY0 = cy0
        batchCellY1 = cy1
        batchScene = scene
        batchDirty = false
        // 图层显隐/整体失效后旧 InkTile 已被替换：丢弃对应 VBO，否则旧对象永远留在 HashMap 里泄漏显存
        if (batchEpoch != scene.epoch) {
            clearTileBuffers()
            batchEpoch = scene.epoch
        }

        // ---- 收集可见瓦片 ----
        lineJobs.clear()
        var fillFloatCount = 0
        for (cy in cy0..cy1) {
            for (cx in cx0..cx1) {
                val tile = scene.tile(grid.cellIndex(cx, cy)) ?: continue
                lineJobs.add(
                    LineJob(
                        tile = tile,
                        segCount = tile.segmentCount,
                    ),
                )
                for (f in tile.fills) {
                    // 扇形是 (n-2) 个三角形 → 6(n-2) 个 float；再加 12 个 float 的包围盒
                    var fanFloats = 0
                    for (l in f.loopStart.indices) {
                        val n = f.loopCount[l]
                        if (n >= 3) fanFloats += 6 * (n - 2)
                    }
                    fillFloatCount += fanFloats + 12
                }
            }
        }

        if (fillVerts.size < fillFloatCount) fillVerts = FloatArray(fillFloatCount + fillFloatCount / 8 + 64)
        fillGroups.clear()
        fillPieces.clear()
        var fillLen = 0

        // ---- 线段：已在缓存里的瓦片直接复用，缺的才建 VBO ----
        // 单帧只建有限几片：一次把 400 多片全建完会让那一帧卡 130ms+，摊到多帧反而更顺。
        // 离开当前批次的瓦片顺手释放显存，避免长距离漫游时缓存无上限增长。
        val currentTiles = HashSet<com.yangshengzhou.moline.modou.InkTile>(lineJobs.size * 2)
        for (job in lineJobs) currentTiles.add(job.tile)
        val cacheIt = tileBufByTile.entries.iterator()
        while (cacheIt.hasNext()) {
            val e = cacheIt.next()
            if (!currentTiles.contains(e.key)) {
                tileGpuBytes -= e.value.instances.toLong() * LINE_STRIDE * 4
                e.value.release()
                cacheIt.remove()
            }
        }
        tileDraws.clear()
        lineInstances = 0
        var complete = true
        val budgetStart = System.nanoTime()
        for (job in lineJobs) {
            val cached = tileBufByTile[job.tile]
            if (cached != null) {
                tileDraws.add(cached)
                lineInstances += cached.instances
                continue
            }
            if (System.nanoTime() - budgetStart > REBUILD_BUDGET_NANOS) {
                // 预算用完：先画已建好的，剩下的下一帧继续（batchRevision 不更新，
                // 下一帧还会进来补齐）
                complete = false
                break
            }
            grid.cellBounds(job.tile.key.toInt(), cellScratch)
            val buf = buildTileBuffer(job, cellScratch)
            if (buf != null) {
                tileDraws.add(buf)
                lineInstances += buf.instances
            }
        }
        if (complete) batchRevision = scene.revision
        batchIncomplete = !complete

        for (job in lineJobs) {
            val tile = job.tile
            for (fi in tile.fills.indices) {
                fillPieces.add(FillPiece(tile.fills[fi], tile.originX, tile.originY))
            }
        }

        // 填充按"实体 + 样式"分组：同一个填充跨多个瓦片时，扇形合成一次、包围盒合成一次，
        // 这样 fills 的 draw call 从"每瓦片 2 次"降到"每个实体 2 次"（40 个填充 ≈ 80 次）。
        fillPieces.sortWith(pieceOrder)
        var groupStart = 0
        while (groupStart < fillPieces.size) {
            val first = fillPieces[groupStart]
            var groupEnd = groupStart + 1
            while (groupEnd < fillPieces.size) {
                val it2 = fillPieces[groupEnd]
                if (it2.chunk.entityIndex != first.chunk.entityIndex) break
                groupEnd++
            }

            val fanStart = fillLen
            // 关键：InkBuilder 在**每个**命中瓦片里都存了该填充的完整轮廓（不裁剪），
            // 所以同一实体只需取第一个 piece 画一次；以前逐瓦片重画，等于把同一块红色
            // 反复叠 90 多次，既重复又会在合并批次后互相抵消（奇偶翻转偶数次 → 空洞）。
            // 顶点存相对该瓦片原点的世界坐标，屏幕位置由每组的 uTileOff 统一换算。
            val chunk = first.chunk
            val vs = chunk.vertices
            val loops = chunk.loopStart.size
            for (l in 0 until loops) {
                val start = chunk.loopStart[l]
                val n = chunk.loopCount[l]
                if (n < 3) continue
                val x0 = vs[start * 2]
                val y0 = vs[start * 2 + 1]
                var i = 1
                while (i < n - 1) {
                    fillVerts[fillLen] = x0
                    fillVerts[fillLen + 1] = y0
                    fillVerts[fillLen + 2] = vs[(start + i) * 2]
                    fillVerts[fillLen + 3] = vs[(start + i) * 2 + 1]
                    fillVerts[fillLen + 4] = vs[(start + i + 1) * 2]
                    fillVerts[fillLen + 5] = vs[(start + i + 1) * 2 + 1]
                    fillLen += 6
                    i++
                }
            }
            val fanCount = fillLen - fanStart
            if (fanCount > 0) {
                val coverStart = fillLen
                var minX = Float.MAX_VALUE
                var minY = Float.MAX_VALUE
                var maxX = -Float.MAX_VALUE
                var maxY = -Float.MAX_VALUE
                var k = 0
                while (k < vs.size) {
                    val x = vs[k]
                    val y = vs[k + 1]
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    k += 2
                }
                val rawMinX = minX
                val rawMinY = minY
                val rawMaxX = maxX
                val rawMaxY = maxY
                // stencil 覆盖盒宁大勿小，否则边缘会缺一条缝；多盖的区域不会上色
                val padX = ((maxX - minX) * 0.01f).coerceAtLeast(1e-4f)
                val padY = ((maxY - minY) * 0.01f).coerceAtLeast(1e-4f)
                minX -= padX
                maxX += padX
                minY -= padY
                maxY += padY
                val o = fillLen
                fillVerts[o] = minX
                fillVerts[o + 1] = minY
                fillVerts[o + 2] = maxX
                fillVerts[o + 3] = minY
                fillVerts[o + 4] = minX
                fillVerts[o + 5] = maxY
                fillVerts[o + 6] = maxX
                fillVerts[o + 7] = minY
                fillVerts[o + 8] = maxX
                fillVerts[o + 9] = maxY
                fillVerts[o + 10] = minX
                fillVerts[o + 11] = maxY
                fillLen += 12
                val style = chunk.style
                fillGroups.add(
                    FillGroupInfo(
                        fanOffset = fanStart / 2,
                        fanCount = fanCount / 2,
                        coverOffset = coverStart / 2,
                        coverVerts = 6,
                        originX = first.originX,
                        originY = first.originY,
                        minX = rawMinX,
                        minY = rawMinY,
                        maxX = rawMaxX,
                        maxY = rawMaxY,
                        r = ((style.argb ushr 16) and 0xFF) / 255f,
                        g = ((style.argb ushr 8) and 0xFF) / 255f,
                        b = (style.argb and 0xFF) / 255f,
                        a = ((style.argb ushr 24) and 0xFF) / 255f,
                    ),
                )
            }
            groupStart = groupEnd
        }

        uploadFills(if (fillLen > 0) fillVerts else null, fillLen)
    }

    /** 为一片瓦片生成独立 VBO（写顶点 + 上传 + 配 VAO）。返回 null 表示这片没有线段。 */
    private fun buildTileBuffer(job: LineJob, bounds: DoubleArray): TileBuf? {
        val segs = job.segCount
        if (segs <= 0) return null
        val floats = segs * LINE_STRIDE
        if (lineData.size < floats) lineData = FloatArray(floats + 64)
        writeTileLines(job)

        val bufIds = IntArray(1)
        GLES30.glGenBuffers(1, bufIds, 0)
        val vbo = bufIds[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, floats * 4, nativeOf(lineData, floats), GLES30.GL_STATIC_DRAW)

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        val vao = vaoIds[0]
        GLES30.glBindVertexArray(vao)
        val strideBytes = LINE_STRIDE * 4
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 8)
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, strideBytes, 16)
        GLES30.glVertexAttribDivisor(3, 1)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, strideBytes, 32)
        GLES30.glVertexAttribDivisor(4, 1)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 1, GLES30.GL_FLOAT, false, strideBytes, 40)
        GLES30.glVertexAttribDivisor(5, 1)
        // 属性 0：平台 quad，静态共享
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cornerVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glVertexAttribDivisor(0, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val buf = TileBuf(job.tile, vbo, vao, segs, bounds[0], bounds[1], bounds[2], bounds[3])
        tileBufByTile[job.tile] = buf
        tileGpuBytes += floats * 4L
        gpuBytes = tileGpuBytes + fillVboBytes
        return buf
    }

    private fun clearTileBuffers() {
        for (b in tileBufByTile.values) {
            tileGpuBytes -= b.instances.toLong() * LINE_STRIDE * 4
            b.release()
        }
        tileBufByTile.clear()
        tileDraws.clear()
        tileGpuBytes = 0L
        lineInstances = 0
        gpuBytes = fillVboBytes.toLong()
    }

    private fun uploadFills(data: FloatArray?, floats: Int) {
        if (floats <= 0) {
            if (fillVbo != 0) {
                GLES30.glDeleteBuffers(1, intArrayOf(fillVbo), 0)
                fillVbo = 0
            }
            fillVboBytes = 0
            gpuBytes = tileGpuBytes + fillVboBytes
            return
        }
        if (fillVbo == 0) {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            fillVbo = ids[0]
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fillVbo)
        val bytes = floats * 4
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes, nativeOf(data!!, floats), GLES30.GL_STREAM_DRAW)
        fillVboBytes = bytes
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        gpuBytes = tileGpuBytes + fillVboBytes
    }

    private fun drawFills(camera: ModouCamera) {
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilMask(0xFF)
        // 填充走默认 VAO（属性 0 直接指到 fillVbo），线走自己的 VAO，互不干扰
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fillVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribDivisor(0, 0)
        val scale = camera.scale

        val viewW = camera.viewWidth
        val viewH = camera.viewHeight
        for (i in fillGroups.indices) {
            val g = fillGroups[i]
            // 批次外扩的瓦片里、已跑到屏幕外的填充直接跳过
            val left = ((g.originX + g.minX - camera.originX) * scale).toFloat()
            val right = ((g.originX + g.maxX - camera.originX) * scale).toFloat()
            val top = ((camera.originY - g.originY - g.maxY) * scale).toFloat()
            val bottom = ((camera.originY - g.originY - g.minY) * scale).toFloat()
            if (right < 0f || left > viewW || bottom < 0f || top > viewH) continue
            val offX = ((g.originX - camera.originX) * scale).toFloat()
            val offY = ((camera.originY - g.originY) * scale).toFloat()
            GLES30.glUniform2f(uFillTileOff, offX, offY)
            // 1) 只戳模板：色掩码关掉，奇偶翻转（同一实体的多瓦片扇形一次画完）
            GLES30.glColorMask(false, false, false, false)
            GLES30.glStencilFunc(GLES30.GL_ALWAYS, 0, 0xFF)
            GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_INVERT)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, g.fanOffset * 8)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, g.fanCount)

            // 2) 用包围盒盖一遍：模板非零处上色，同时把模板清零
            GLES30.glColorMask(true, true, true, true)
            GLES30.glStencilFunc(GLES30.GL_NOTEQUAL, 0, 0xFF)
            GLES30.glStencilOp(GLES30.GL_ZERO, GLES30.GL_ZERO, GLES30.GL_ZERO)
            GLES30.glUniform4f(uFillColor, g.r, g.g, g.b, g.a)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, g.coverOffset * 8)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, g.coverVerts)
            frameDrawCalls += 2
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
    }

    private fun nativeOf(data: FloatArray, floats: Int = data.size): FloatBuffer {
        var cached = fillNative
        if (cached == null || cached.capacity() < floats) {
            cached = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            fillNative = cached
        }
        cached.clear()
        cached.put(data, 0, floats)
        cached.position(0)
        return cached
    }

    fun release() {
        clearTileBuffers()
        if (fillVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(fillVbo), 0)
        fillVbo = 0
        fillVboBytes = 0
        lineInstances = 0
        fillGroups.clear()
        gpuBytes = 0L
        if (cornerVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(cornerVao), 0)
            cornerVao = 0
        }
        if (cornerVbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(cornerVbo), 0)
            cornerVbo = 0
        }
        if (lineProgram != 0) GLES30.glDeleteProgram(lineProgram)
        if (fillProgram != 0) GLES30.glDeleteProgram(fillProgram)
        if (gridProgram != 0) GLES30.glDeleteProgram(gridProgram)
        if (gridVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(gridVao), 0)
            gridVao = 0
        }
        if (gridVbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(gridVbo), 0)
            gridVbo = 0
        }
        lineProgram = 0
        fillProgram = 0
        gridProgram = 0
    }

    private fun linkProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES30.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, v)
        GLES30.glAttachShader(program, f)
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw IllegalStateException("Modou program link failed: $log")
        }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Modou shader compile failed: $log")
        }
        return shader
    }

    /** 一个填充实体在批次里的两段几何：扇形（戳模板）+ 包围盒（上色），外加所属瓦片原点。 */
    private class FillGroupInfo(
        val fanOffset: Int,
        val fanCount: Int,
        val coverOffset: Int,
        val coverVerts: Int,
        val originX: Double,
        val originY: Double,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val a: Float,
    )

    /** 某瓦片里某填充实体的一段几何，附带该瓦片原点（几何顶点相对它存储）。 */
    private class FillPiece(
        val chunk: com.yangshengzhou.moline.modou.FillChunk,
        val originX: Double,
        val originY: Double,
    )

    private companion object {
        /** 每实例：p0(2) p1(2) rgba(4) dash(2) width(1) */
        const val LINE_STRIDE = 11

        /** 渐进加载期间两次批次重建的最小间隔：瓦片还在排队时不要一片一重建（NS）。 */
        const val REBUILD_MIN_INTERVAL_NANOS = 160_000_000L

        /** 单帧用于"为新瓦片建 VBO"的时间预算，超了就下一帧继续（NS）。 */
        const val REBUILD_BUDGET_NANOS = 8_000_000L

        val LINE_VS = """
            #version 300 es
            layout(location = 0) in vec2 a_corner;
            layout(location = 1) in vec2 a_p0;
            layout(location = 2) in vec2 a_p1;
            layout(location = 3) in vec4 a_color;
            layout(location = 4) in vec2 a_dash;
            layout(location = 5) in float a_width;

            uniform vec2 uScale;
            uniform vec2 uTileOff;
            uniform vec2 uView;
            uniform float uMinWidth;

            out vec4 vColor;
            out vec2 vDash;
            out float vDist;
            out float vEdge;
            out float vHalfWidth;

            void main() {
                vec2 p0 = vec2(a_p0.x * uScale.x, -a_p0.y * uScale.y) + uTileOff;
                vec2 p1 = vec2(a_p1.x * uScale.x, -a_p1.y * uScale.y) + uTileOff;
                vec2 d = p1 - p0;
                float len = length(d);
                vec2 dir = len > 1e-5 ? d / len : vec2(1.0, 0.0);
                vec2 nrm = vec2(-dir.y, dir.x);
                float widthPx = max(a_width * uScale.x, uMinWidth);
                float halfW = widthPx * 0.5 + 0.45;
                vec2 base = mix(p0, p1, a_corner.x);
                base += dir * ((a_corner.x * 2.0 - 1.0) * halfW);
                vec2 pos = base + nrm * (a_corner.y * halfW);
                vDist = len * a_corner.x;
                vEdge = a_corner.y * halfW;
                vHalfWidth = widthPx * 0.5;
                vDash = a_dash * uScale.x;
                vColor = a_color;
                gl_Position = vec4(pos.x / uView.x * 2.0 - 1.0, 1.0 - pos.y / uView.y * 2.0, 0.0, 1.0);
            }
        """.trimIndent()

        val LINE_FS = """
            #version 300 es
            precision mediump float;
            in vec4 vColor;
            in vec2 vDash;
            in float vDist;
            in float vEdge;
            in float vHalfWidth;
            out vec4 fragColor;
            void main() {
                // 虚线 LOD：一个周期不足 4px 时按实线画（缩远后虚线糊成一片反而更脏）
                float period = vDash.x + vDash.y;
                if (period >= 4.0) {
                    if (mod(vDist, period) > vDash.x) discard;
                }
                float cov = 1.0 - smoothstep(vHalfWidth - 0.5, vHalfWidth + 0.5, abs(vEdge));
                if (cov <= 0.0) discard;
                fragColor = vec4(vColor.rgb, vColor.a * cov);
            }
        """.trimIndent()

        val FILL_VS = """
            #version 300 es
            layout(location = 0) in vec2 a_pos;
            uniform vec2 uScale;
            uniform vec2 uTileOff;
            uniform vec2 uView;
            void main() {
                vec2 p = vec2(a_pos.x * uScale.x, -a_pos.y * uScale.y) + uTileOff;
                gl_Position = vec4(p.x / uView.x * 2.0 - 1.0, 1.0 - p.y / uView.y * 2.0, 0.0, 1.0);
            }
        """.trimIndent()

        val FILL_FS = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                // 填充统一压到 32% 不透明度：满不透明的实心填充在深底上会糊成死白色块，
                // 把底下的线盖住；弱化后既能看出"有肉"，又保留里面的线（对齐 ODA / HiCAD 的观感）。
                fragColor = vec4(uColor.rgb, uColor.a * 0.32);
            }
        """.trimIndent()

        val GRID_VS = """
            #version 300 es
            layout(location = 0) in vec2 a_pos;
            void main() {
                gl_Position = vec4(a_pos, 0.0, 1.0);
            }
        """.trimIndent()

        val GRID_FS = """
            #version 300 es
            precision mediump float;
            uniform vec2 uOrigin;
            uniform vec2 uView;
            uniform float uScale;
            uniform float uSpacing;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                // gl_FragCoord 原点在左下，worldY 要按视口高度换算回左上系
                float wx = mod(uOrigin.x + gl_FragCoord.x / uScale, uSpacing);
                float wy = mod(uOrigin.y - (uView.y - gl_FragCoord.y) / uScale, uSpacing);
                float d = min(min(wx, uSpacing - wx), min(wy, uSpacing - wy)) * uScale;
                float a = 1.0 - smoothstep(0.0, 1.0, d);
                fragColor = vec4(uColor.rgb, uColor.a * a);
            }
        """.trimIndent()
    }
}




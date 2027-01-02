package com.yangshengzhou.moline.modou

import android.content.Context
import android.graphics.PixelFormat
import android.util.AttributeSet
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.VelocityTracker
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.modou.gl.EglCore
import com.yangshengzhou.moline.modou.gl.ModouRenderer

private const val TAG = "Modou"

/**
 * Modou 画布：SurfaceView + 自管 EGL 线程 + 按需渲染。
 *
 * 与 `GLSurfaceView` 的区别在帧调度：这里没有"以 60fps 无条件重绘"的循环，
 * 只有 手指在动 / 有瓦片在建 / 惯性未停 这三种情况才出帧。
 * 静止时 GPU 完全空转，功耗和发热都低，而一旦拖动就是每帧必刷——手感是这么来的。
 */
class ModouView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    val camera = ModouCamera()

    @Volatile
    private var scene: ModouScene? = null

    @Volatile
    private var backgroundColor: Int = 0xFFFFFFFF.toInt()

    @Volatile
    private var dirty = true

    /** 相机每帧变化后的回调；在渲染线程调用，UI 侧要自己 post 回主线程。 */
    @Volatile
    var cameraListener: (() -> Unit)? = null

    /** 轻点回调（世界无关，给屏幕坐标）：测量、拾取等交互由上层接管。 */
    @Volatile
    var tapListener: ((Float, Float) -> Unit)? = null

    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapMoved = false
    private val touchSlop: Int by lazy { android.view.ViewConfiguration.get(context).scaledTouchSlop }

    /** 首次打开是否已定位（之后不再自动改相机）。 */
    @Volatile
    private var fitted = false

    /** 用户点「适应视图」时置位，下一帧整图适配。 */
    @Volatile
    private var fitRequested = false

    /**
     * 首次打开定位：图纸在 1:1 下放不下时按 100% 停在图纸中心，
     * 这样只构建视口内的瓦片，大图纸首屏明显更快；
     * 本身比视口还小的图纸直接整图适配，避免缩在屏幕中间。
     */
    private fun placeInitialCamera() {
        val b = scene?.bounds ?: return
        val vw = (if (camera.viewWidth > 0f) camera.viewWidth else width).toDouble()
        val vh = (if (camera.viewHeight > 0f) camera.viewHeight else height).toDouble()
        // 还没量到视口就等下一帧，否则 fit 会算出 NaN 相机
        if (vw <= 0.0 || vh <= 0.0) return
        val spanX = (b[2] - b[0]).coerceAtLeast(1e-9)
        val spanY = (b[3] - b[1]).coerceAtLeast(1e-9)
        if (spanX <= vw && spanY <= vh) {
            camera.fit(b[0], b[1], b[2], b[3])
        } else {
            camera.actualSize((b[0] + b[2]) * 0.5, (b[1] + b[3]) * 0.5)
        }
        fitted = true
    }

    /** 工作区网格开关（设置项「网格线」）。 */
    @Volatile
    private var gridOn = false

    private val lock = Object()
    private var renderThread: RenderThread? = null

    private var lastTouchX = 0f
    private var lastTouchY = 0f

    @Volatile
    private var flingVx = 0f

    @Volatile
    private var flingVy = 0f

    /** 手指是否按在屏幕上（含捏合）：手势期间把构建预算压到最低，优先保证手跟手。 */
    @Volatile
    private var touching = false

    /** detach 时会 recycle，重新 attach 后要重新获取，否则 addMovement 会崩。 */
    private var velocityTracker: VelocityTracker? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor.toDouble()
                if (factor.isFinite() && factor > 0.0) {
                    camera.zoomBy(factor, detector.focusX, detector.focusY)
                    requestRender()
                }
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                camera.zoomBy(2.0, e.x, e.y)
                requestRender()
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                flingVx = velocityX
                flingVy = velocityY
                requestRender()
                return true
            }
        },
    )

    init {
        holder.addCallback(this)
        holder.setFormat(PixelFormat.OPAQUE)
        isFocusable = true
        isClickable = true
        setWillNotDraw(true)
    }

    // ---------------------------------------------------------------- 公开 API

    /** 换图：投递模型与样式来源，相机自动 fit。旧场景的缓存与构建线程随之释放。 */
    fun setDrawing(model: DrawingModel, styleSource: ModouStyleSource = PlainStyleSource) {
        val newScene = ModouScene(model = model, styleSource = styleSource)
        var old: ModouScene? = null
        synchronized(lock) {
            old = scene
            scene = newScene
            fitted = false
            fitRequested = false
            dirty = true
            lock.notifyAll()
        }
        old?.close()
    }

    fun setCanvasBackground(argb: Int) {
        backgroundColor = argb
        requestRender()
    }

    fun setGridVisible(on: Boolean) {
        gridOn = on
        requestRender()
    }

    /** 将世界点定位到视口中心，可一并设定缩放（文字搜索结果定位用）。 */
    fun focusOn(worldX: Double, worldY: Double, targetScale: Double? = null) {
        camera.focusOn(worldX, worldY, targetScale)
        fitted = true
        requestRender()
    }

    /** 适配整图。 */
    fun fitToView() {
        fitted = true
        fitRequested = true
        requestRender()
    }

    /** 打开图纸时的默认视图：大图纸按 1:1 停在图纸中心，小图纸整图适配。 */
    fun startActualSize() {
        placeInitialCamera()
        requestRender()
    }

    /** 恢复上次的视图（缩放/原点），并标记为已定位，避免首个 onSizeChanged 又fit一次。 */
    fun restoreView(scale: Float, originX: Double, originY: Double) {
        if (!scale.isFinite() || scale <= 0f) return
        camera.setScale(scale.toDouble())
        camera.originX = originX
        camera.originY = originY
        fitted = true
        requestRender()
    }

    fun cameraSnapshot(): CameraSnapshot = camera.snapshot()

    /** 已就绪瓦片占可见区域的比例（0..1），可用来显示"渲染中"。 */
    fun readyRatio(): Float {
        val s = scene ?: return 0f
        val rect = DoubleArray(4)
        camera.visibleRect(rect)
        return s.readyRatio(rect)
    }

    /** 引擎运行指标（瓦片数、线段数、缓存占用、就绪比例），用于调试面板与验收。 */
    fun stats(): ModouStats? {
        val s = scene ?: return null
        val rect = DoubleArray(4)
        camera.visibleRect(rect)
        return ModouStats(
            entities = s.model.entityCount,
            tiles = s.builtTiles,
            segments = s.builtSegments,
            poolBytes = s.pool.bytes,
            buildMillis = s.buildMillis,
            readyRatio = s.readyRatio(rect),
        )
    }

    /** 图层可见性：隐藏集合变化会清空显示列表缓存并重建（与缩放无关的一次性失效）。 */
    fun setHiddenLayers(hidden: Set<Int>) {
        scene?.setHiddenLayers(hidden)
        requestRender()
    }

    fun screenToWorld(screenX: Float, screenY: Float, out: DoubleArray) {
        require(out.size >= 2)
        out[0] = camera.worldX(screenX)
        out[1] = camera.worldY(screenY)
    }

    /** 屏幕点拾取：容差按像素给，内部换算成世界单位后交给空间网格。 */
    fun pick(screenX: Float, screenY: Float, tolerancePx: Float = 8f): ModouPicker.Pick? {
        val s = scene ?: return null
        return ModouPicker.pick(
            model = s.model,
            grid = s.grid,
            worldX = camera.worldX(screenX),
            worldY = camera.worldY(screenY),
            toleranceWorld = tolerancePx / camera.scale,
            hiddenLayers = s.hiddenLayers,
        )
    }

    /** 对象捕捉：返回吸附后的世界坐标；无可用捕捉点时返回 null。 */
    fun snap(screenX: Float, screenY: Float, tolerancePx: Float = 18f): ModouPicker.Snap? {
        val s = scene ?: return null
        return ModouPicker.snap(
            model = s.model,
            grid = s.grid,
            worldX = camera.worldX(screenX),
            worldY = camera.worldY(screenY),
            toleranceWorld = tolerancePx / camera.scale,
            hiddenLayers = s.hiddenLayers,
        )
    }

    /** 纯平移（供外部按钮/定位用）。 */
    fun panByPx(dx: Float, dy: Float) {
        camera.panByPx(dx, dy)
        requestRender()
    }

    /** 以屏幕点为中心缩放（供 +/- 按钮用）。 */
    fun zoomBy(factor: Double) {
        camera.zoomBy(factor, camera.viewWidth * 0.5f, camera.viewHeight * 0.5f)
        requestRender()
    }

    fun requestRender() {
        synchronized(lock) {
            dirty = true
            lock.notifyAll()
        }
    }

    // ---------------------------------------------------------------- 触摸

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (scene == null) return super.onTouchEvent(event)
        val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
        tracker.addMovement(event)
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                touching = true
                lastTouchX = event.x
                lastTouchY = event.y
                tapDownX = event.x
                tapDownY = event.y
                tapMoved = false
                flingVx = 0f
                flingVy = 0f
                requestRender()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                tapMoved = true
                touching = true
                flingVx = 0f
                flingVy = 0f
            }

            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (dx != 0f || dy != 0f) {
                        camera.panByPx(dx, dy)
                        requestRender()
                    }
                }
                if (!tapMoved) {
                    val mx = event.x - tapDownX
                    val my = event.y - tapDownY
                    if (mx * mx + my * my > touchSlop.toFloat() * touchSlop) tapMoved = true
                }
                lastTouchX = event.x
                lastTouchY = event.y
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                tracker.computeCurrentVelocity(1000)
                val vx = tracker.xVelocity
                val vy = tracker.yVelocity
                if (!scaleDetector.isInProgress && vx.isFinite() && vy.isFinite()) {
                    flingVx = vx
                    flingVy = vy
                }
                tracker.clear()
                if (event.actionMasked == MotionEvent.ACTION_UP &&
                    !tapMoved && !scaleDetector.isInProgress
                ) {
                    tapListener?.invoke(event.x, event.y)
                }
                requestRender()
            }
        }
        return true
    }

    // ---------------------------------------------------------------- Surface 生命周期

    override fun surfaceCreated(holder: SurfaceHolder) {
        startRenderThread(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        requestRender()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopRenderThread()
    }

    override fun onDetachedFromWindow() {
        stopRenderThread()
        scene?.close()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private fun startRenderThread(holder: SurfaceHolder) {
        if (renderThread != null) return
        val thread = RenderThread(holder.surface)
        renderThread = thread
        thread.start()
    }

    private fun stopRenderThread() {
        val thread = renderThread ?: return
        thread.shutdown()
        renderThread = null
        try {
            thread.join(1200)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    // ---------------------------------------------------------------- 渲染线程

    private inner class RenderThread(private val surface: Any) : Thread("Modou-GL") {
        private val egl = EglCore()
        private val renderer = ModouRenderer().apply {
            // 发丝线最小宽度：1 物理像素偏淡，跟满 density（2.6px）会把桌椅这类小构件糊成色块。
            // 取 ~0.75px + 着色器 0.45px 抗锯齿边：既看得清，又留得住家具/设备里的空隙。
            minStrokePx = (resources.displayMetrics.density * 0.29f).coerceIn(0.7f, 1.1f)
        }
        private var running = true
        private var lastFrameNanos = 0L
        private var lastLogNanos = 0L
        private var framesSinceLog = 0

        /** 上一次通知给 UI 叠层的相机状态：加载瓦片时相机不动，不必每帧都去刷主线程。 */
        private var lastCamX = Double.NaN
        private var lastCamY = Double.NaN
        private var lastCamScale = Double.NaN
        private var lastCamW = 0f
        private var lastCamH = 0f

        /** 最近 120 帧的帧时间（ms），用于 p50/p95/jank 统计。 */
        private val frameTimes = FloatArray(120)
        private var frameCursor = 0

        /** drawFrame 内部耗时累计（ns），用于定位"时间花在哪"。 */
        private var profileDrawNanos = 0L
        private var profilePumpNanos = 0L
        private var profileSwapNanos = 0L

        fun shutdown() {
            synchronized(lock) {
                running = false
                lock.notifyAll()
            }
        }

        override fun run() {
            if (!egl.create(surface)) {
                Log.e(TAG, "EGL 初始化失败：egl.create 返回 false")
                return
            }
            try {
                renderer.onSurfaceCreated()
            } catch (t: Throwable) {
                Log.e(TAG, "GL 初始化失败（着色器/程序链接）", t)
                egl.release()
                return
            }
            Log.i(TAG, "GL 就绪：${egl.width()}x${egl.height()}")
            try {
                renderLoop()
            } finally {
                // 退出渲染线程必须归还 GL 资源：否则每次 surface 重建/页面进出都漏一套
                // program、VBO 与 EGL 上下文，反复进出必耗尽显存。
                renderer.release()
                egl.release()
            }
        }

        private fun renderLoop() {
            while (true) {
                val drawNow = synchronized(lock) {
                    if (!running) return
                    // 静止且无待补瓦片时挂起，不做空转重绘（省电、避免弱 GPU 上帧率掉到个位数）
                    val s0 = scene
                    // 瓦片还没全部建完（帧预算摊到多帧）时不能挂起，否则剩下的瓦片永远不出现。
                    val idle = !dirty && !(s0 != null && s0.hasPending) && !renderer.batchIncomplete &&
                        flingVx == 0f && flingVy == 0f
                    if (idle) {
                        lock.wait(1000)
                        false
                    } else {
                        // 先清脏标记再画：绘制期间到来的 requestRender 会重新置脏，下一帧必刷。
                        dirty = false
                        true
                    }
                }
                if (!drawNow) continue
                val width = egl.width()
                val height = egl.height()
                if (width > 0 && height > 0) {
                    drawFrame(width, height)
                    val ts = System.nanoTime()
                    val ok = egl.swapBuffers()
                    profileSwapNanos += System.nanoTime() - ts
                    if (!ok) return
                } else {
                    Thread.sleep(16)
                }
                synchronized(lock) {
                    if (!running) return
                    val s = scene
                    val pending = s != null && s.hasPending
                    val flinging = flingVx != 0f || flingVy != 0f
                    if (pending || flinging || renderer.batchIncomplete) {
                        lock.wait(1)
                    } else if (!dirty) {
                        lock.wait(400)
                    }
                }
            }
        }

        private fun drawFrame(width: Int, height: Int) {
            framesSinceLog++
            val now = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) 0f else (now - lastFrameNanos) / 1e9f
            if (lastFrameNanos != 0L) {
                frameTimes[frameCursor % frameTimes.size] = (now - lastFrameNanos) / 1_000_000f
                frameCursor++
            }
            lastFrameNanos = now

            camera.viewWidth = width.toFloat()
            camera.viewHeight = height.toFloat()

            val s = scene
            if (s != null) {
                // 首次：大图纸按 100% 定位到图纸中心（只建视口内瓦片），小图纸整图适配
                if (fitRequested) {
                    fitRequested = false
                    val b = s.bounds
                    camera.fit(b[0], b[1], b[2], b[3])
                } else if (!fitted) {
                    placeInitialCamera()
                }
                applyFling(dt)
                val rect = DoubleArray(4)
                camera.visibleRect(rect)
                s.prepare(rect, camera.worldX(width * 0.5f), camera.worldY(height * 0.5f))
                // 手势期间只花 2ms 补瓦片（手跟手优先），静止时给 6ms，首帧 12ms 抢首屏
                val budget = when {
                    dt == 0f -> 12L
                    touching || flingVx != 0f || flingVy != 0f -> 2L
                    else -> 6L
                }
                val tp = System.nanoTime()
                s.pumpAsync(budget)
                profilePumpNanos += System.nanoTime() - tp
                if (now - lastLogNanos > 1_000_000_000L) {
                    lastLogNanos = now
                    val stats = frameStats()
                    Log.i(
                        TAG,
                        "帧：${width}x$height tiles=${s.builtTiles} segs=${s.builtSegments} " +
                            "pool=${s.pool.size} pending=${s.pendingCount} " +
                            "ready=${"%.2f".format(s.readyRatio(rect))} scale=${camera.scale} " +
                            "fps=$framesSinceLog p50=${"%.1f".format(stats[0])} " +
                            "p95=${"%.1f".format(stats[1])} jank=${stats[2].toInt()} " +
                            "draws=${renderer.frameDrawCalls} " +
                            "tDraw=${"%.1f".format(profileDrawNanos / 1e6 / framesSinceLog.coerceAtLeast(1))} " +
                            "tPump=${"%.1f".format(profilePumpNanos / 1e6 / framesSinceLog.coerceAtLeast(1))} " +
                            "tBatch=${"%.1f".format(renderer.frameBatchMillis)} " +
                            "tSwap=${"%.1f".format(profileSwapNanos / 1e6 / framesSinceLog.coerceAtLeast(1))}",
                    )
                    framesSinceLog = 0
                    profileDrawNanos = 0L
                    profilePumpNanos = 0L
                    profileSwapNanos = 0L
                }
            }

            renderer.backgroundColor = backgroundColor
            renderer.gridVisible = gridOn
            val t0 = System.nanoTime()
            renderer.drawFrame(s, camera)
            profileDrawNanos += System.nanoTime() - t0
            if (camera.originX != lastCamX || camera.originY != lastCamY ||
                camera.scale != lastCamScale || camera.viewWidth != lastCamW ||
                camera.viewHeight != lastCamH
            ) {
                lastCamX = camera.originX
                lastCamY = camera.originY
                lastCamScale = camera.scale
                lastCamW = camera.viewWidth
                lastCamH = camera.viewHeight
                cameraListener?.invoke()
            }
        }

        /** 最近帧时间的 [p50, p95, 超过 16.7ms 的帧数]，单位 ms。 */
        private fun frameStats(): FloatArray {
            val n = minOf(frameCursor, frameTimes.size)
            if (n <= 0) return floatArrayOf(0f, 0f, 0f)
            val copy = FloatArray(n)
            System.arraycopy(frameTimes, 0, copy, 0, n)
            copy.sort()
            var jank = 0
            for (i in 0 until n) if (copy[i] > 16.7f) jank++
            return floatArrayOf(
                copy[(n * 0.5f).toInt().coerceIn(0, n - 1)],
                copy[(n * 0.95f).toInt().coerceIn(0, n - 1)],
                jank.toFloat(),
            )
        }

        private fun applyFling(dtSeconds: Float) {
            val vx = flingVx
            val vy = flingVy
            if (vx == 0f && vy == 0f) return
            if (dtSeconds <= 0f || dtSeconds > 0.1f) return
            camera.panByPx(vx * dtSeconds, vy * dtSeconds)
            val decay = Math.pow(0.02, dtSeconds.toDouble()).toFloat() // 每秒衰减到 2%
            flingVx = if (Math.abs(vx * decay) < 8f) 0f else vx * decay
            flingVy = if (Math.abs(vy * decay) < 8f) 0f else vy * decay
        }
    }
}

package com.yangshengzhou.moline.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.HitTester

/**
 * 绘制 Surface：UI 线程采集手势写入 [ViewMatrix]（volatile 快照），
 * 专用渲染线程按需重绘（ADR-003）。
 * 手势仅支持缩放 / 平移 / 双击放大（不支持旋转，图纸方向恒定）。
 * 点击经 [onTap] 回调给上层；属性拾取经 [pickEntity]。
 */
class CadSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    private val viewMatrix = ViewMatrix()
    private val renderPipeline = RenderPipeline(viewMatrix)

    @Volatile private var running = false
    private var renderThread: RenderThread? = null

    private val lock = Object()
    @Volatile private var dirty = true

    /** 待渲染线程应用的状态快照。 */
    @Volatile private var currentModel: DrawingModel? = null
    @Volatile private var pendingModel: DrawingModel? = null
    @Volatile private var pendingHidden: Set<Int>? = null
    @Volatile private var pendingOverlay: MeasureOverlay? = null
    @Volatile private var pendingAnnotations: AnnotationLayer? = null
    @Volatile private var pendingSearch: FloatArray? = null
    // 区分“未下发”与“下发 null 清除”：null 本身不能表达清除意图
    @Volatile private var pendingOverlaySet = false
    @Volatile private var pendingAnnotationsSet = false
    @Volatile private var pendingSearchSet = false
    @Volatile private var pendingFit = false

    /** 待恢复的查看位置 [cx, cy, scale]；fit 应用后生效，避免被 fit 覆盖。 */
    @Volatile private var pendingRestore: FloatArray? = null

    /** 测量/属性模式下点击（非拖动）回调：屏幕坐标。 */
    @Volatile var onTap: ((Float, Float) -> Unit)? = null

    /**
     * 批注绘制手势捕获：非 null 时完全接管触摸（禁用平移/缩放/双击），
     * 回调 (屏幕x, 屏幕y, 动作)，动作 0=按下 1=移动 2=抬起。
     */
    @Volatile var annotationCapture: ((Float, Float, Int) -> Unit)? = null

    /** 缩放比例变化回调（相对适应屏幕基准的百分比），渲染线程调用。 */
    @Volatile var onZoomChanged: ((Int) -> Unit)? = null

    /** 手势（拖动/捏合/惯性滑动）结束后回调：UI 层用于持久化查看位置。 */
    @Volatile var onGestureEnd: (() -> Unit)? = null

    private var isScaling = false

    /** 惯性滑动回调（Choreographer 帧驱动），新触摸/捏合/销毁时终止。 */
    private var flingCallback: Choreographer.FrameCallback? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                stopFling()
                isScaling = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                viewMatrix.scaleAround(detector.scaleFactor, detector.focusX, detector.focusY)
                requestRender()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
                onGestureEnd?.invoke()
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                viewMatrix.scaleAround(2f, e.x, e.y)
                requestRender()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap?.invoke(e.x, e.y)
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (!isScaling) {
                    stopFling()
                    viewMatrix.pan(-distanceX, -distanceY)
                    requestRender()
                }
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                if (!isScaling) startFling(velocityX, velocityY)
                return true
            }
        },
    )

    init {
        holder.addCallback(this)
    }

    /** 加载图纸并适配视图；restore 非空时在 fit 后恢复上次查看位置。 */
    fun setModel(model: DrawingModel, restore: FloatArray? = null) {
        currentModel = model
        pendingModel = model
        pendingFit = true
        pendingRestore = restore?.takeIf { it.size == 3 }
        requestRender()
    }

    fun setLayerFilter(hidden: Set<Int>) {
        pendingHidden = hidden
        requestRender()
    }

    /** 字体替换解析器：由设置下发，下一帧生效。 */
    fun setFontResolver(resolver: ((String) -> Typeface?)?) {
        renderPipeline.fontResolver = resolver
        requestRender()
    }

    /** 无字体命中时的兜底字体（打包字体，不用系统字族）。 */
    fun setFallbackTypeface(typeface: Typeface?) {
        renderPipeline.fallbackTypeface = typeface
        requestRender()
    }

    /** 渲染选项：网格开关 / 线宽开关 / 文字倍率，下一帧生效。 */
    fun setDrawOptions(gridVisible: Boolean, lineWidths: Boolean, textScale: Float) {
        renderPipeline.gridVisible = gridVisible
        renderPipeline.lineWidthsEnabled = lineWidths
        renderPipeline.textScaleFactor = textScale
        requestRender()
    }

    /** 快速模式开关：大图纸换流畅（统一细线、跳过微小实体与文字）。 */
    fun setFastMode(enabled: Boolean) {
        renderPipeline.fastMode = enabled
        requestRender()
    }

    /** 图纸对比：叠加第二张图纸（按包围盒中心对齐），以强调色显示。 */
    fun setCompare(model: DrawingModel, offsetX: Float, offsetY: Float) {
        renderPipeline.compareModel = model
        renderPipeline.compareOffsetX = offsetX
        renderPipeline.compareOffsetY = offsetY
        renderPipeline.compareVisible = true
        requestRender()
    }

    /** 清除对比图纸。 */
    fun clearCompare() {
        renderPipeline.compareModel = null
        renderPipeline.compareVisible = false
        requestRender()
    }

    fun setMeasureOverlay(overlay: MeasureOverlay?) {
        pendingOverlay = overlay
        pendingOverlaySet = true
        requestRender()
    }

    /** 批注层：审图标记随画布渲染；传 null 清除。 */
    fun setAnnotations(layer: AnnotationLayer?) {
        pendingAnnotations = layer
        pendingAnnotationsSet = true
        requestRender()
    }

    /** 文字搜索高亮框（世界坐标 minX,minY,maxX,maxY）；传 null 清除。 */
    fun setSearchHighlight(rect: FloatArray?) {
        pendingSearch = rect
        pendingSearchSet = true
        requestRender()
    }

    /** 把世界点对准视图中心（保持当前缩放）：文字搜索定位用。 */
    fun centerOn(worldX: Float, worldY: Float) {
        viewMatrix.restoreCenter(worldX, worldY, viewMatrix.scale)
        requestRender()
    }

    private val worldScratch = FloatArray(2)
    private val centerScratch = FloatArray(2)

    /** 屏幕坐标 → 世界坐标（复用 scratch，仅单次点击路径调用，勿缓存返回值）。 */
    fun screenToWorld(screenX: Float, screenY: Float): FloatArray {
        viewMatrix.screenToWorld(screenX, screenY, worldScratch)
        return worldScratch
    }

    /** 当前视图中心的世界坐标（持久化查看位置用）。 */
    fun centerWorld(): FloatArray {
        viewMatrix.centerWorld(centerScratch)
        return centerScratch
    }

    /** 将当前图纸重新适配到视图。 */
    fun fitToView() {
        pendingFit = true
        requestRender()
    }

    /** 当前视图矩阵快照（导出用，ADR-014）。 */
    fun viewMatrixSnapshot(): ViewMatrix = viewMatrix.copy()

    /** 屏幕坐标拾取实体（ADR-013）。 */
    fun pickEntity(screenX: Float, screenY: Float, tolPx: Float): HitTester.PickResult? {
        val world = screenToWorld(screenX, screenY)
        val tol = tolPx / viewMatrix.scale
        return renderPipeline.pick(world[0], world[1], tol)
    }

    /** 屏幕坐标对象捕捉（端点 / 中点 / 交点 / 圆心），返回世界坐标候选；无候选返回 null。 */
    fun snapToEntity(screenX: Float, screenY: Float, tolPx: Float): MeasureMath.SnapCandidate? {
        val world = screenToWorld(screenX, screenY)
        val tol = tolPx / viewMatrix.scale
        return renderPipeline.snap(world[0], world[1], tol)
    }

    /** 世界坐标拾取实体（点到线距离等场景，容差为 world tolPx / scale）。 */
    fun pickWorldEntity(wx: Float, wy: Float, tolPx: Float): HitTester.PickResult? =
        renderPipeline.pick(wx, wy, tolPx / viewMatrix.scale)

    override fun surfaceCreated(holder: SurfaceHolder) {
        // 先置 running：旧线程可能仍在绘制上一帧，它会看到该标志并继续用新 surface 出图
        running = true
        synchronized(lock) {
            val current = renderThread
            if (current != null && current.isAlive) {
                lock.notifyAll()
                return
            }
            renderThread = RenderThread().also { it.start() }
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        viewMatrix.viewWidth = width.toFloat()
        viewMatrix.viewHeight = height.toFloat()
        requestRender()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        stopFling()
        synchronized(lock) { lock.notifyAll() }
        val thread = renderThread ?: return
        runCatching { thread.join(200) }
        // 仍在绘制（大图纸一帧可达数秒）时不置空：由线程退出时自行清理，避免出现两条渲染线程
        if (!thread.isAlive) renderThread = null
    }

    /** View 从窗口移除时同样停掉渲染循环，避免线程滞留。 */
    override fun onDetachedFromWindow() {
        running = false
        stopFling()
        synchronized(lock) { lock.notifyAll() }
        super.onDetachedFromWindow()
    }

    private fun requestRender() {
        synchronized(lock) {
            dirty = true
            lock.notifyAll()
        }
    }

    /**
     * 惯性滑动：Choreographer 帧驱动，速度按指数摩擦衰减（约 0.4s 内停稳），
     * 位移方向与拖动一致（pan 跟随手指方向）。
     */
    private fun startFling(velocityX: Float, velocityY: Float) {
        stopFling()
        if (kotlin.math.abs(velocityX) < FLING_MIN_PX_S && kotlin.math.abs(velocityY) < FLING_MIN_PX_S) return
        var vx = velocityX
        var vy = velocityY
        var lastNanos = 0L
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(nanos: Long) {
                if (lastNanos == 0L) {
                    lastNanos = nanos
                    Choreographer.getInstance().postFrameCallback(this)
                    return
                }
                val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = nanos
                viewMatrix.pan(vx * dt, vy * dt)
                requestRender()
                val decay = kotlin.math.exp(-dt / FLING_DECAY_S)
                vx *= decay
                vy *= decay
                if (kotlin.math.abs(vx) < FLING_MIN_PX_S && kotlin.math.abs(vy) < FLING_MIN_PX_S) {
                    flingCallback = null
                    // 惯性滑动停稳后再存一次，保证记录的是最终停住的位置
                    post { onGestureEnd?.invoke() }
                } else {
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
        flingCallback = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }

    /** 终止惯性滑动（新触摸、捏合、surface 销毁时调用）。 */
    private fun stopFling() {
        flingCallback?.let { Choreographer.getInstance().removeFrameCallback(it) }
        flingCallback = null
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 批注绘制模式：接管全部触摸事件，禁用平移/缩放，逐点转发给绘制回调
        val capture = annotationCapture
        if (capture != null) {
            stopFling()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> capture(event.x, event.y, ACTION_DOWN)
                MotionEvent.ACTION_MOVE -> capture(event.x, event.y, ACTION_MOVE)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> capture(event.x, event.y, ACTION_UP)
            }
            return true
        }
        // 仅缩放 + 平移：双指旋转已移除，保证图纸方向恒定、操作可预期
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            onGestureEnd?.invoke()
        }
        return true
    }

    private inner class RenderThread : Thread() {
        override fun run() {
            try {
                while (running) {
                    try {
                        val shouldDraw: Boolean
                        synchronized(lock) {
                            while (running && !dirty) {
                                runCatching { lock.wait(200) }
                            }
                            shouldDraw = running && dirty
                            if (shouldDraw) dirty = false
                        }
                        if (!shouldDraw) continue
                        applyPending()
                        drawFrame()
                    } catch (_: Throwable) {
                        // 任何渲染异常（含 Error）都不能杀死渲染线程，否则黑屏不可恢复
                    }
                }
            } finally {
                // 线程退出时自清引用；若此时 surface 仍有效（绘制期间被重建过），
                // 必须补一条线程，否则视图永久黑屏。
                synchronized(lock) {
                    if (renderThread === this) renderThread = null
                    if (running) renderThread = RenderThread().also { it.start() }
                }
            }
        }

        private fun applyPending() {
            val model = pendingModel
            if (model != null) {
                renderPipeline.setModel(model)
                pendingModel = null
            }
            pendingHidden?.let {
                renderPipeline.setLayerFilter(it)
                pendingHidden = null
            }
            if (pendingOverlaySet) {
                renderPipeline.overlay = pendingOverlay
                pendingOverlay = null
                pendingOverlaySet = false
            }
            if (pendingAnnotationsSet) {
                renderPipeline.annotations = pendingAnnotations
                pendingAnnotations = null
                pendingAnnotationsSet = false
            }
            if (pendingSearchSet) {
                renderPipeline.searchHighlight = pendingSearch
                pendingSearch = null
                pendingSearchSet = false
            }
            if (pendingFit) {
                currentModel?.let {
                    viewMatrix.fitToView(
                        robustBoundsOf(it.geometry) ?: BoundingBox(0f, 0f, 1f, 1f),
                        viewMatrix.viewWidth,
                        viewMatrix.viewHeight,
                    )
                }
                pendingFit = false
                // 恢复查看位置须在 fit 之后（fit 会重置平移与缩放）
                pendingRestore?.let { r ->
                    viewMatrix.restoreCenter(r[0], r[1], r[2])
                    pendingRestore = null
                }
            }
        }

        private fun drawFrame() {
            if (!holder.surface.isValid) return
            // 渲染异常（surface 短暂失效等）不能杀死渲染线程，否则黑屏不可恢复
            try {
                val canvas: Canvas = holder.lockCanvas() ?: return
                try {
                    renderPipeline.draw(canvas)
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
                // 缩放百分比变化时通知 UI（相对适应屏幕基准）
                val ratio = viewMatrix.scale / viewMatrix.baseScale
                val percent = if (ratio.isFinite()) (ratio * 100f).toInt() else 100
                if (percent != lastZoomPercent) {
                    lastZoomPercent = percent
                    // 渲染线程回调必须切回主线程，避免上层直接操作 UI/Compose 状态
                    val cb = onZoomChanged
                    if (cb != null) post { cb(percent) }
                }
            } catch (_: Throwable) {
                // 忽略本帧，下一帧重试；Error 同样不能杀线程
            }
        }

        private var lastZoomPercent = -1
    }

    private companion object {
        /** 惯性摩擦时间常数（秒）与停稳阈值（px/s）。 */
        const val FLING_DECAY_S = 0.35f
        const val FLING_MIN_PX_S = 40f

        /** 批注手势动作码。 */
        const val ACTION_DOWN = 0
        const val ACTION_MOVE = 1
        const val ACTION_UP = 2
    }
}

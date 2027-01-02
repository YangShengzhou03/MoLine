package com.yangshengzhou.moline.oda

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES10
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.io.File

/**
 * ODA 内核的渲染载体：自有渲染线程 + 独立 EGL 上下文，内核的创建/出图/视图操作全部在该线程同步执行
 * （`WinOpenGL.txv` 依赖调用线程有当前 GL 上下文，跨线程调用会拿到空设备）。
 *
 * 内核同一时刻只持有一张图：打开新图前先销毁设备并 [OdaKernel.close]。
 */
class OdaView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    /** 图纸加载状态。 */
    sealed interface State {
        data class Ready(val layouts: List<String>, val layoutIndex: Int) : State

        /** [reason] 为内核初始化失败原因，null 表示图纸本身打不开。 */
        data class Failed(val reason: String?) : State
    }

    var onState: ((State) -> Unit)? = null

    private val dataDir = File(context.filesDir, "oda")
    private val fontDir = File(context.filesDir, "fonts")
    private val renderThread = HandlerThread("OdaRender").apply { start() }
    private val queue = Handler(renderThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var egl: OdaEgl? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var rendererWidth = 0
    private var rendererHeight = 0
    private var rendererReady = false
    private var documentOpen = false
    private var kernelLocked = false

    /** 已排队但尚未打开的图纸：Surface 未就绪时先挂起，等 EGL 上下文可用再初始化内核。 */
    private var pendingOpen: String? = null

    /** 导出时恢复打开要保留的布局索引；-1 表示不指定。 */
    private var pendingLayout = -1

    /** 已主动让出内核锁（导出期间）：此时 Surface 变化不得自行重新打开图纸。 */
    private var kernelSuspended = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                enqueue { OdaKernel.scale(factor); render() }
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                enqueue { OdaKernel.translate(-distanceX, -distanceY); render() }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                enqueue { OdaKernel.extent(); render() }
                return true
            }
        },
    )

    init {
        holder.setFormat(PixelFormat.OPAQUE)
        holder.addCallback(this)
    }

    /** 打开一张 DWG（在渲染线程完成内核初始化、打开与首次出图）。 */
    fun open(path: String) = enqueue {
        pendingOpen = path
        openOnRenderThread()
    }

    /**
     * 导出前让出内核：关掉图纸并释放全局内核锁，但保留 EGL 上下文与渲染线程；
     * 离屏链路拿锁出图后调 [resumeKernel] 重新打开。[onSuspended] 在主线程回调。
     */
    fun suspendKernel(path: String, onSuspended: () -> Unit) = enqueue {
        kernelSuspended = true
        destroyRenderer()
        if (documentOpen) {
            runCatching { OdaKernel.close() }
            documentOpen = false
        }
        releaseKernel()
        pendingOpen = path
        mainHandler.post(onSuspended)
    }

    /** 导出完成后重新打开图纸并恢复布局（[suspendKernel] 的另一半）。 */
    fun resumeKernel(path: String, layoutIndex: Int) = enqueue {
        kernelSuspended = false
        pendingOpen = path
        pendingLayout = layoutIndex
        openOnRenderThread()
    }

    /** 缩放到全部实体（顶栏「适应视图」）。 */
    fun fitToExtents() = enqueue { if (documentOpen && rendererReady) { OdaKernel.extent(); render() } }

    /** 切换到指定布局（索引来自 [State.Ready.layouts]）。 */
    fun setLayout(index: Int) = enqueue {
        if (!documentOpen || !rendererReady) return@enqueue
        OdaKernel.setLayout(index)
        render()
    }

    fun release() {
        enqueue {
            pendingOpen = null
            pendingLayout = -1
            kernelSuspended = false
            destroyRenderer()
            if (documentOpen) {
                OdaKernel.close()
                documentOpen = false
            }
            releaseKernel()
            egl?.release()
            egl = null
        }
        renderThread.quitSafely()
    }

    // ---- SurfaceHolder.Callback ----

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        enqueue { onSurfaceChanged(holder.surface, width, height) }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        enqueue { teardownRenderer() }
    }

    // ---- 手势：全部落到渲染线程 ----

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(event)
        return true
    }

    // ---- 渲染线程 ----

    private fun onSurfaceChanged(surface: Surface, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        if (egl?.isBound != true) {
            egl?.release()
            val created = OdaEgl()
            if (created.create(surface)) {
                egl = created
            } else {
                created.release()
                Log.e(TAG, "EGL 创建失败")
                dispatch(State.Failed(null))
                return
            }
        }
        // 内核初始化要求当前线程已有 EGL 上下文，open 早于 Surface 到达时在这里补开
        openOnRenderThread()
        if (!documentOpen) return
        // 尺寸未变且设备已在：重复的 surfaceChanged 直接跳过，避免白重建渲染设备
        if (rendererReady && rendererWidth == width && rendererHeight == height) return
        // 尺寸变化必须重建设备：内核只在 createRenderer 时拿到绘制区尺寸
        destroyRenderer()
        if (createRenderer(width, height)) {
            // 设备尺寸变了，视图矩阵必须重新适应，否则仍是旧尺寸下的画面
            OdaKernel.extent()
            render()
        }
    }

    private fun openOnRenderThread() {
        if (kernelSuspended) return
        val path = pendingOpen ?: return
        // Surface 还没就绪时内核初始化没有当前上下文，odInitialize 会抛 OdError 直接 abort
        if (egl?.isBound != true) return
        pendingOpen = null
        acquireKernel()
        destroyRenderer()
        if (documentOpen) {
            OdaKernel.close()
            documentOpen = false
        }
        val bootError = OdaKernel.boot(context, dataDir)
        if (bootError != null) {
            releaseKernel()
            dispatch(State.Failed(bootError))
            return
        }
        if (!OdaKernel.open(path)) {
            Log.e(TAG, "图纸打开失败 $path")
            releaseKernel()
            dispatch(State.Failed(null))
            return
        }
        documentOpen = true
        val restoreLayout = pendingLayout
        pendingLayout = -1
        // 字体注册依赖已打开的数据库（内核内部读 g_pContext->m_pDb），必须在 open 之后
        OdaKernel.loadFonts(fontDir)
        val w = surfaceWidth
        val h = surfaceHeight
        val surfaceReady = w > 0 && h > 0
        if (surfaceReady && !createRenderer(w, h)) {
            releaseKernel()
            dispatch(State.Failed(null))
            return
        }
        if (documentOpen && restoreLayout >= 0) {
            runCatching { OdaKernel.setLayout(restoreLayout) }
        }
        if (surfaceReady) {
            // 首次出图先缩放到全图，避免停在空视图上
            OdaKernel.extent()
            render()
        }
        dispatch(State.Ready(OdaKernel.layouts(), OdaKernel.currentLayout()))
    }

    private fun createRenderer(width: Int, height: Int): Boolean {
        val ok = runCatching { OdaKernel.createRenderer(width, height) }.getOrDefault(false)
        if (!ok) Log.e(TAG, "渲染设备创建失败 ${width}x$height")
        rendererReady = ok
        rendererWidth = if (ok) width else 0
        rendererHeight = if (ok) height else 0
        return ok
    }

    private fun render() {
        if (!rendererReady) return
        val gl = egl ?: return
        // 内核按 ACI 调色板出图，实体多为白色，画布只能给深色底
        GLES10.glClearColor(0f, 0f, 0f, 1f)
        GLES10.glClear(GLES10.GL_COLOR_BUFFER_BIT or GLES10.GL_DEPTH_BUFFER_BIT)
        OdaKernel.renderFrame()
        gl.swapBuffers()
    }

    private fun destroyRenderer() {
        if (!rendererReady) return
        runCatching { OdaKernel.destroyRenderer() }
        rendererReady = false
        rendererWidth = 0
        rendererHeight = 0
    }

    private fun teardownRenderer() {
        destroyRenderer()
        egl?.release()
        egl = null
        surfaceWidth = 0
        surfaceHeight = 0
    }

    private fun dispatch(state: State) {
        mainHandler.post { onState?.invoke(state) }
    }

    /** 内核只持有一张图，拿到锁才允许占用图纸与渲染设备。 */
    private fun acquireKernel() {
        if (kernelLocked) return
        OdaKernel.renderLock.lock()
        kernelLocked = true
    }

    private fun releaseKernel() {
        if (!kernelLocked) return
        OdaKernel.renderLock.unlock()
        kernelLocked = false
    }

    /** 渲染线程投递；[r] 内部的异常必须就地消化，HandlerThread 上没有未捕获异常兜底。 */
    private fun enqueue(r: Runnable) {
        queue.post {
            try {
                r.run()
            } catch (t: Throwable) {
                Log.e(TAG, "渲染线程异常", t)
            }
        }
    }

    private companion object {
        const val TAG = "Moline/Oda"
    }
}

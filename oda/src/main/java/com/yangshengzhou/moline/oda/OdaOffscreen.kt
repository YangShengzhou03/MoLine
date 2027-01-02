package com.yangshengzhou.moline.oda

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES10
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * 用看图内核把 DWG 画到离屏 pbuffer，再读回位图。列表缩略图与「DWG 转 PDF/图片」共用这条链路。
 *
 * 内核同一时刻只持有一张图，所以必须和看图页抢 [OdaKernel.renderLock]；
 * 抢不到就放弃（返回 null），由调用方决定回落策略。
 * 全部调用在调用线程上完成——EGL 上下文与当前线程绑定，跨线程拿不到设备。
 */
object OdaOffscreen {

    private const val TAG = "OdaOffscreen"

    /** 列表缩略图的边长。 */
    const val THUMB_WIDTH = 360
    const val THUMB_HEIGHT = 270

    fun thumbnail(context: Context, path: String): Bitmap? =
        render(context, path, THUMB_WIDTH, THUMB_HEIGHT, waitSeconds = 2)

    /**
     * 同步渲染，调用方需在后台线程执行。
     *
     * @param waitSeconds 等待内核锁的秒数；0 表示完全不等待
     */
    fun render(
        context: Context,
        path: String,
        width: Int,
        height: Int,
        waitSeconds: Int,
    ): Bitmap? {
        if (!OdaKernel.abiSupported) return null
        if (!OdaKernel.renderLock.tryLock(waitSeconds.toLong(), TimeUnit.SECONDS)) return null
        val egl = OdaEgl()
        var opened = false
        var rendering = false
        try {
            val size = fitPbuffer(egl, width, height) ?: return null
            // pbuffer 已绑定为当前线程的 EGL 上下文，此时才能初始化内核：
            // 冷启动还没打开过看图页时，首页 DWG 缩略图与工具箱转 PDF/PNG 都靠这里把内核拉起来。
            if (!OdaKernel.isBooted) {
                val error = OdaKernel.boot(context.applicationContext, File(context.filesDir, "oda"))
                if (error != null) return null
            }
            if (!OdaKernel.open(path)) return null
            opened = true
            OdaKernel.loadFonts(File(context.filesDir, "fonts"))
            if (!OdaKernel.createRenderer(size.first, size.second)) return null
            rendering = true
            // 先缩放到全图，否则截到的是图纸里存的默认视图
            OdaKernel.extent()
            OdaKernel.renderFrame()
            return readPixels(size.first, size.second)
        } catch (t: Throwable) {
            // 内核/EGL/文件的失败都表现为"没有缩略图"，必须留日志才能定位到具体环节
            Log.w(TAG, "offscreen render failed: $path", t)
            return null
        } finally {
            if (rendering) runCatching { OdaKernel.destroyRenderer() }
            if (opened) runCatching { OdaKernel.close() }
            egl.release()
            OdaKernel.renderLock.unlock()
        }
    }

    /** pbuffer 有设备上限，建不出来就按比例缩小重试三次。 */
    private fun fitPbuffer(egl: OdaEgl, width: Int, height: Int): Pair<Int, Int>? {
        var w = width
        var h = height
        repeat(3) {
            if (egl.createPbuffer(w, h)) return w to h
            w = w * 2 / 3
            h = h * 2 / 3
        }
        return null
    }

    /** 读回 pbuffer 并翻转成位图：GL 原点在左下，位图存左上。 */
    private fun readPixels(width: Int, height: Int): Bitmap? {
        val size = width * height * 4
        val raw = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        GLES10.glReadPixels(0, 0, width, height, GLES10.GL_RGBA, GLES10.GL_UNSIGNED_BYTE, raw)
        if (GLES10.glGetError() != GLES10.GL_NO_ERROR) return null
        val rowBytes = width * 4
        val flipped = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        val row = ByteArray(rowBytes)
        for (y in 0 until height) {
            raw.position((height - 1 - y) * rowBytes)
            raw.get(row)
            flipped.position(y * rowBytes)
            flipped.put(row)
        }
        flipped.rewind()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(flipped)
        }
    }
}

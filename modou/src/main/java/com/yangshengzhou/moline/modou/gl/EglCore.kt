package com.yangshengzhou.moline.modou.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.util.Log

/**
 * 极简 EGL 封装：一个线程一套 display/context/surface，开 stencil 缓冲给奇偶填充用。
 * 刻意不用 GLSurfaceView——它的渲染线程用自己的驱动，跟我们"按需渲染 + 渐进构建"的
 * 帧调度对不上，直接管 EGL 更可控。
 */
internal class EglCore {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null

    fun create(surface: Any): Boolean {
        if (createInternal(surface)) return true
        // 中途失败时把已拿到的 display/context/surface 还回去，不能留给下一次 create 覆盖
        release()
        return false
    }

    private fun createInternal(surface: Any): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false

        // 4× MSAA：填充（stencil 奇偶）和线段的边缘靠多重采样做抗锯齿，
        // 否则斜边/圆边会出现台阶，放大看很明显。取不到就退回非 MSAA 配置。
        config = chooseConfig(samples = 4) ?: chooseConfig(samples = 0) ?: return false
        val contextAttrs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttrs, 0)
        if (context == EGL14.EGL_NO_CONTEXT) return false
        val surfaceAttrs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, surfaceAttrs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false
        val ok = EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
        if (ok) {
            val s = IntArray(1)
            EGL14.eglGetConfigAttrib(display, config, EGL14.EGL_SAMPLES, s, 0)
            Log.i("Modou", "EGL 就绪 samples=${s[0]}")
        }
        return ok
    }

    fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(display, eglSurface)

    /** 选配置：samples>0 时要求多重采样缓冲，取不到返回 null 由调用方降级。 */
    private fun chooseConfig(samples: Int): EGLConfig? {
        val attrs = if (samples > 0) {
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_STENCIL_SIZE, 8,
                EGL14.EGL_SAMPLE_BUFFERS, 1,
                EGL14.EGL_SAMPLES, samples,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE,
            )
        } else {
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, OPENGL_ES3_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_STENCIL_SIZE, 8,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE,
            )
        }
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, numConfigs, 0) ||
            numConfigs[0] <= 0
        ) {
            return null
        }
        return configs[0]
    }

    fun width(): Int = query(EGL14.EGL_WIDTH)

    fun height(): Int = query(EGL14.EGL_HEIGHT)

    private fun query(what: Int): Int {
        val out = IntArray(1)
        EGL14.eglQuerySurface(display, eglSurface, what, out, 0)
        return out[0]
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
        config = null
    }

    companion object {
        /** EGL_OPENGL_ES3_BIT_KHR */
        const val OPENGL_ES3_BIT = 0x0040
    }
}


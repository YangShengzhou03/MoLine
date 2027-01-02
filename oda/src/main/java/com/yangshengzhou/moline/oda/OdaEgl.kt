package com.yangshengzhou.moline.oda

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.util.Log

/**
 * ODA 内核专用的极简 EGL 封装：一个实例独占一套 display/context/surface。
 *
 * 上下文必须是 OpenGL ES 1.1：内核链接 libGLESv1_CM，未定义符号全是 glVertexPointer、
 * glLoadIdentity 这类固定管线函数，且 .so 内无任何 EGL 符号，只往宿主当前上下文里画。
 * 建 ES2 上下文时这些调用全部失效，画面恒为黑屏。
 */
internal class OdaEgl {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

    /** 是否已在当前线程绑定成功；内核初始化与绘制都要求上下文已 MakeCurrent。 */
    var isBound = false
        private set

    /** 绑定到窗口 Surface（看图页用）。 */
    fun create(window: Any): Boolean {
        val config = prepare(EGL14.EGL_WINDOW_BIT) ?: return false
        surface = EGL14.eglCreateWindowSurface(display, config, window, intArrayOf(EGL14.EGL_NONE), 0)
        return bind()
    }

    /** 绑定到离屏 pbuffer（缩略图渲染用，不需要窗口也能出图）。 */
    fun createPbuffer(width: Int, height: Int): Boolean {
        val config = prepare(EGL14.EGL_PBUFFER_BIT) ?: return false
        surface = EGL14.eglCreatePbufferSurface(
            display,
            config,
            intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE),
            0,
        )
        return bind()
    }

    fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(display, surface)

    /** 建 display + ES1.1 上下文，返回可用于建 surface 的 config。 */
    private fun prepare(surfaceType: Int): EGLConfig? {
        release()
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val config = chooseConfig(surfaceType) ?: return null
        context = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 1, EGL14.EGL_NONE),
            0,
        )
        return if (context == EGL14.EGL_NO_CONTEXT) null else config
    }

    private fun bind(): Boolean {
        if (surface == EGL14.EGL_NO_SURFACE) return false
        val current = EGL14.eglMakeCurrent(display, surface, surface, context)
        isBound = current
        if (!current) Log.w(TAG, "eglMakeCurrent 失败 0x${Integer.toHexString(EGL14.eglGetError())}")
        return current
    }

    private fun chooseConfig(surfaceType: Int): EGLConfig? {
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 24,
            EGL14.EGL_STENCIL_SIZE, 8,
            EGL14.EGL_SURFACE_TYPE, surfaceType,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] <= 0) {
            return null
        }
        return configs[0]
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
        isBound = false
    }

    private companion object {
        const val TAG = "Moline/Oda"
    }
}

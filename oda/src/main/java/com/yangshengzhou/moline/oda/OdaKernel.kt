package com.yangshengzhou.moline.oda

import android.content.Context
import android.os.Build
import android.util.Log
import com.modouengine.cadview.ModouDwgJni
import java.io.File
import java.util.concurrent.locks.ReentrantLock

/**
 * ODA 绘图内核（libmodou_jni.so）的唯一入口。
 *
 * 内核只提供 arm64-v8a 预编译库，其余 ABI 上 [abiSupported] 为 false，
 * 调用方据此降级为"该机型无法打开 DWG"，不让类初始化去撞 UnsatisfiedLinkError。
 *
 * 内核同一时刻只持有一张图（全局 g_pContext），看图页与缩略图渲染必须互斥，
 * 全部内核调用都由 [renderLock] 串行化。
 */
object OdaKernel {

    val abiSupported: Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }

    /** 内核单文档互斥锁：持锁期间独占图纸与渲染设备。 */
    internal val renderLock = ReentrantLock()

    private var booted = false
    private var bootError: String? = null

    /**
     * 内核是否已初始化。看图页在自己的 EGL 上下文里初始化；
     * 离屏链路只有在 pbuffer 上下文成功绑定之后才补做初始化（见 [OdaOffscreen.render]）。
     * 没有任何 EGL 当前上下文时绝不能调 [boot]——内核抛 OdError 跨边界会直接崩进程。
     */
    val isBooted: Boolean get() = booted

    /**
     * 内核初始化（幂等）。dataDir 交给内核存放缓存与字体索引。
     * 成功返回 null，失败返回可直接展示的原因。
     */
    fun boot(context: Context, dataDir: File): String? {
        bootError?.let { return it }
        if (booted) return null
        if (!abiSupported) {
            bootError = "该机型不支持 DWG 内核"
            return bootError
        }
        // 内核会在 dataDir 下写缓存与字体索引，目录不存在时初始化直接失败
        if (!dataDir.isDirectory && !dataDir.mkdirs()) {
            bootError = "内核目录不可写"
            return bootError
        }
        // 内核初始化要读 <dataDir>/adinit.dat（字符映射表）与 SHX 字体，随 APK 打包后解出
        copySupport(context.applicationContext, dataDir)
        // 内核按 dataDir + "adinit.dat" 直接拼接，路径必须以分隔符结尾
        val detail = OdaNative.initSafe(dataDir.absolutePath + "/")
        if (detail == "active") {
            booted = true
            return null
        }
        Log.e(TAG, "内核初始化失败")
        // 不在失败处锁死：离屏链路先用 pbuffer 上下文尝试，万一失败，看图页带着窗口上下文还能再试一次
        return "看图内核初始化失败"
    }

    /** 注册字体目录（ttf/ttc/shx），让 DWG 文字按内置字体出图。必须在 open 之后调用。 */
    fun loadFonts(dir: File) {
        if (dir.isDirectory) runCatching { ModouDwgJni.loadFont(dir.absolutePath) }
    }

    /** 打开图纸（内核同一时刻只持有单张图）。 */
    fun open(path: String): Boolean = ModouDwgJni.openSafe(path)

    fun close() = ModouDwgJni.close()

    fun createRenderer(width: Int, height: Int): Boolean =
        ModouDwgJni.createRenderer(width, height)

    fun renderFrame() = ModouDwgJni.renderFrame()

    fun destroyRenderer() = ModouDwgJni.destroyRenderer()

    fun translate(dx: Float, dy: Float) = ModouDwgJni.viewTranslate(dx, dy)

    fun scale(factor: Float) = ModouDwgJni.viewScale(factor)

    /** 缩放到全屏范围（双击 / 适应视图）。 */
    fun extent() = ModouDwgJni.viewExtent()

    /** 布局名。内核把整表拼成一个字符串返回（"Model|Layout1"），按 | 拆开。 */
    fun layouts(): List<String> =
        ModouDwgJni.viewGetLayouts()?.split('|')?.filter { it.isNotBlank() }.orEmpty()

    fun currentLayout(): Int = ModouDwgJni.viewGetCurrLayout()

    fun setLayout(index: Int) = ModouDwgJni.viewSetLayout(index)

    /** 把内核初始化依赖的字符映射表与 SHX 字体解到 dataDir（内容未变则跳过）。 */
    private fun copySupport(context: Context, dataDir: File) {
        val names = context.assets.list(SUPPORT_DIR) ?: return
        for (name in names) {
            val target = File(dataDir, name)
            val size = runCatching {
                context.assets.open("$SUPPORT_DIR/$name").use { it.available().toLong() }
            }.getOrDefault(-1L)
            if (size <= 0 || (target.isFile && target.length() == size)) continue
            runCatching {
                context.assets.open("$SUPPORT_DIR/$name").use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            }
        }
    }

    /** 内核依赖的静态资源目录（assets/support）。 */
    private const val SUPPORT_DIR = "support"

    private const val TAG = "Moline/Oda"
}

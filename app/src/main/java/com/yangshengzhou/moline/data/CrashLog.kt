package com.yangshengzhou.moline.data

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地崩溃日志（零权限、零网络、零遥测）。
 *
 * 捕获主进程未处理异常，写入 `filesDir/crash/crash-<时间戳>.txt`（最多保留 5 份），
 * 下次启动时由界面询问用户是否导出。日志只留在设备本地，是否发送完全由用户决定，
 * 导出走系统分享 / 剪贴板，不构成任何自动上传。
 *
 * 解析在独立 `:parser` 进程进行，其崩溃由 [com.yangshengzhou.moline.parser.ParserClient]
 * 的超时与错误回传兜底，不在此捕获范围内。
 */
object CrashLog {

    private const val DIR = "crash"
    private const val MAX_FILES = 5

    /** 安装前的系统默认处理器：记录后转交，保持原有崩溃退出行为。 */
    private val systemHandler = Thread.getDefaultUncaughtExceptionHandler()

    /** 防止 Activity 重建时重复安装（否则异常会被重复记录）。 */
    private var installed = false

    /** 注册主进程未处理异常捕获；须在 Application / Activity 最早处调用。 */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(appContext, thread, throwable) }
            systemHandler?.uncaughtException(thread, throwable)
        }
    }

    /** 写入一份崩溃日志；失败静默（崩溃路径上不能再抛异常）。 */
    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val dir = File(context.filesDir, DIR)
        if (!dir.exists() && !dir.mkdirs()) return
        val stale = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (stale.size >= MAX_FILES) stale.drop(MAX_FILES - 1).forEach { it.delete() }
        val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val body = "Thread: ${thread.name}\nTime: ${Date()}\n\n$sw"
        runCatching { File(dir, "crash-$ts.txt").writeText(body) }
    }

    /** 最新一份崩溃日志内容；无则 null。 */
    fun latest(context: Context): String? {
        val dir = File(context.filesDir, DIR) ?: return null
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }
            ?: return null
        val file = files.firstOrNull() ?: return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** 清除全部崩溃日志（用户处理完成后调用，避免每次启动重复提示）。 */
    fun clear(context: Context) {
        runCatching { File(context.filesDir, DIR).listFiles()?.forEach { it.delete() } }
    }

    /** 环境诊断信息：版本 / 系统 / 设备，附在崩溃日志前供反馈定位。 */
    fun diagnostics(context: Context): String {
        val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            pkg?.longVersionCode ?: 0L
        } else {
            @Suppress("DEPRECATION")
            (pkg?.versionCode?.toLong()) ?: 0L
        }
        return buildString {
            appendLine("App: ${pkg?.versionName ?: "unknown"} ($versionCode)")
            appendLine("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        }
    }
}

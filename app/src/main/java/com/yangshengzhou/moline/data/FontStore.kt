package com.yangshengzhou.moline.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.yangshengzhou.moline.core.ShxFonts
import java.io.File
import java.io.IOException

/**
 * 字体文件的本地存储（filesDir/fonts）：支撑 SHX/TTF 字体替换。
 * 仅保存 .ttf/.otf/.ttc，拷贝进私有目录，避免长期持有外部 Uri 权限。
 * 渲染字体全部来自本仓库（内置 + 导入），不使用系统字族（ADR-041）。
 */
class FontStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir: File = File(appContext.filesDir, "fonts")
    private val cache = java.util.Collections.synchronizedMap(HashMap<String, Typeface?>())

    companion object {
        /** 无字体命中时的默认字体（内置中文字体，非系统字体）。 */
        const val DEFAULT_FONT_NAME = "simfang.ttf"

        /** 单个导入字体的体积上限（32MB）：超限拒绝，避免超大文件拖垮主线程/占满存储。 */
        const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
    }

    /** 内置字体：HiCAD 公开符号字体 + 中文字体（随 APK 打包）。 */
    private val builtinAssets = listOf(
        "symbol_asme.ttf",
        "symbol_iso.ttf",
        "PviewSymbol.ttf",
        "simfang.ttf",
        "simsun.ttc",
    )

    /** 首次使用前把内置字体资源复制到私有字体目录（仅缺失时复制）。 */
    fun ensureBuiltins() {
        if (!dir.exists()) dir.mkdirs()
        for (name in builtinAssets) {
            val target = File(dir, name)
            if (target.exists() && target.length() > 0L) continue
            runCatching {
                appContext.assets.open("fonts/$name").use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            }
        }
    }

    /** 启动时恢复已导入的 SHX 形文件到全局注册表（进程重启后仍需生效）。 */
    fun restoreShx() {
        if (!dir.exists()) return
        dir.listFiles()?.filter { it.isFile && it.name.lowercase().endsWith(".shx") }?.forEach {
            runCatching { ShxFonts.register(it.name, it.readBytes()) }
        }
    }

    /** 是否为内置字体（内置字体不可删除）。 */
    fun isBuiltin(name: String): Boolean =
        builtinAssets.any { it.equals(name, ignoreCase = true) }

    /** 已导入 + 内置字体文件名（按名称排序）。 */
    fun fonts(): List<String> {
        ensureBuiltins()
        return (dir.listFiles()?.filter { it.isFile && it.name.isFontFile() } ?: emptyList())
            .sortedBy { it.name.lowercase() }
            .map { it.name }
    }

    /** 从 Uri 导入一个字体文件，返回落盘文件名；失败返回 null。 */
    fun import(uri: Uri): String? {
        if (!dir.exists()) dir.mkdirs()
        // 净化文件名，防止 provider 返回带路径分隔符的名字导致写入逃逸出字体目录
        val raw = displayName(uri) ?: uri.lastPathSegment ?: return null
        val name = raw.substringAfterLast('/').substringAfterLast('\\')
        if (name.isBlank() || !name.lowercase().isFontFile()) return null
        val size = fileSize(uri)
        if (size != null && size > MAX_IMPORT_BYTES) return null
        val target = uniqueFile(dir, name)
        return try {
            val input = try {
                appContext.contentResolver.openInputStream(uri)
            } catch (t: Throwable) {
                null
            } ?: return null
            input.use { src ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        // size 元数据可能缺失，复制过程仍需硬性限流，避免占满存储
                        if (total > MAX_IMPORT_BYTES) throw IOException("font too large")
                        out.write(buf, 0, n)
                    }
                }
            }
            // SHX 形文件需注册到全局注册表，渲染时按笔画绘制（非 TypeFace）
            if (target.name.lowercase().endsWith(".shx")) {
                val ok = runCatching {
                    ShxFonts.register(target.name, target.readBytes())
                }.getOrDefault(false)
                if (!ok) {
                    target.delete()
                    return null
                }
            }
            target.name
        } catch (it: Throwable) {
            // 导入失败删除半截文件，避免占用字体目录与后续误识别
            target.delete()
            null
        }
    }

    /** 删除一个已导入字体（同时清缓存）；内置字体不可删除。 */
    fun delete(name: String) {
        if (isBuiltin(name)) return
        cache.remove(name)
        ShxFonts.remove(name)
        File(dir, name).takeIf { it.exists() }?.delete()
    }

    /** 默认字体：无字体命中时的兜底，保证不落到系统字族。 */
    fun defaultTypeface(): Typeface? = runCatching {
        Typeface.createFromAsset(appContext.assets, "fonts/$DEFAULT_FONT_NAME")
    }.getOrNull()

    /** 读取已导入 / 内置字体的 Typeface（结果缓存，坏文件缓存 null 不重试）。 */
    fun typeface(name: String): Typeface? {
        if (cache.containsKey(name)) return cache[name]
        if (isBuiltin(name)) ensureBuiltins()
        val f = File(dir, name)
        val created = if (f.exists() && !name.lowercase().endsWith(".shx")) {
            runCatching { Typeface.createFromFile(f) }.getOrNull()
        } else null
        cache[name] = created
        return created
    }

    private fun fileSize(uri: Uri): Long? = runCatching {
        appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.SIZE)
            if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) c.getLong(idx) else null
        }
    }.getOrNull()

    private fun displayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    /** 重名时追加 (n) 后缀，避免覆盖已导入字体。 */
    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (f.exists()) {
            f = File(dir, "$base($n)$ext")
            n++
        }
        return f
    }

    private fun String.isFontFile(): Boolean {
        val l = lowercase()
        return l.endsWith(".ttf") || l.endsWith(".otf") || l.endsWith(".ttc") || l.endsWith(".shx")
    }
}

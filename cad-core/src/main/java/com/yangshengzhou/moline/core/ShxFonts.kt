package com.yangshengzhou.moline.core

import java.util.concurrent.ConcurrentHashMap

/**
 * 已导入 SHX 形文件注册表（全局，渲染线程只读）。
 *
 * 键为归一化字体名（去路径/扩展名、大写），与 STYLE 的字体文件名匹配；
 * 命中后 [RenderPipeline][com.yangshengzhou.moline.engine.RenderPipeline] 用笔画绘制，
 * 未命中仍走 TrueType 替换字体。
 */
object ShxFonts {

    private val cache = ConcurrentHashMap<String, ShxFont>()

    /** 常见 SHX 主字体 → 配套大字体（工程字 = gbenor + gbcbig）。 */
    private val BIG_FONT_FOR_MAIN = mapOf(
        "gbenor" to "gbcbig",
        "gbeitc" to "gbcbig",
        "txt" to "gbcbig",
        "simplex" to "gbcbig",
        "hzfs" to "gbcbig",
        "hzdx" to "gbcbig",
    )

    /** 注册（或替换）一个 SHX；解析失败返回 false。 */
    fun register(name: String, bytes: ByteArray): Boolean {
        val font = ShxFont.parse(bytes) ?: return false
        cache[normalize(name)] = font
        return true
    }

    fun get(name: String): ShxFont? = cache[normalize(name)]

    /**
     * 主字体 → 配套大字体（STYLE 未带大字体字段时的兜底）。
     * 仅在对应大字体已导入时返回。
     */
    fun bigFontFor(main: String): ShxFont? {
        val key = normalize(main).lowercase()
        if (key.isEmpty()) return null
        if (Regex("^(gbcbig|hztxt|hzdx|hzfs)").containsMatchIn(key)) return null
        val big = BIG_FONT_FOR_MAIN[key] ?: return null
        return cache[big.uppercase()]
    }

    fun remove(name: String) {
        cache.remove(normalize(name))
    }

    fun clear() = cache.clear()

    val size: Int get() = cache.size

    private fun normalize(name: String): String =
        name.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .uppercase()
}

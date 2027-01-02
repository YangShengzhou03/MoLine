package com.yangshengzhou.moline.modou

import android.graphics.Typeface
import com.yangshengzhou.moline.core.TextEntity

/**
 * 笔锋 Nib —— 字体替换表（SHX / TrueType 名 → 系统字体）。
 *
 * ODA 的做法是把 `romans.shx` 这类笔画字体真正解析成折线再渲染，
 * 这样任何设备上字形完全一致；我们要在纯 Kotlin 里走到那一步之前，
 * 先做**按字族归类**的替换：把常见的 SHX 名映射到最接近的系统字体，
 * 中文图纸（gbcbig / hztxt / 大字体）优先用衬线/黑体，观感立刻接近桌面 CAD。
 *
 * 命名沿用工程里的"墨"体系：笔锋 = 字形层。
 */
object NibFonts {

    private val serif: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
    private val serifBold: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    private val sans: Typeface by lazy { Typeface.SANS_SERIF }
    private val sansBold: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val mono: Typeface by lazy { Typeface.MONOSPACE }

    /** 中文大字体候选（按顺序取第一个系统里存在的）。 */
    private val cjkCandidates = listOf("SimSun", "Noto Serif CJK SC", "Source Han Serif SC", "Droid Sans Fallback")

    private val cjkTypeface: Typeface? by lazy {
        for (name in cjkCandidates) {
            val tf = runCatching { Typeface.create(name, Typeface.NORMAL) }.getOrNull()
            if (tf != null && tf != Typeface.DEFAULT) return@lazy tf
        }
        null
    }

    private val cjkBoldTypeface: Typeface? by lazy {
        for (name in cjkCandidates) {
            val tf = runCatching { Typeface.create(name, Typeface.BOLD) }.getOrNull()
            if (tf != null && tf != Typeface.DEFAULT) return@lazy tf
        }
        null
    }

    /**
     * 选字体：先看 STYLE 表里的 SHX/TTF 名，再看解析器给的 fontHint。
     * 返回 null 表示交给调用方的默认字体。
     */
    fun typefaceOf(text: TextEntity): Typeface? {
        val name = text.fontFile.lowercase().substringBeforeLast('.')
        val big = text.bigFontFile.lowercase()
        val hasCjk = text.content.any { it.code in 0x2E80..0x9FFF || it.code in 0xF900..0xFAFF }
        val bold = text.runs.any { it.bold }

        if (name.isNotEmpty()) {
            when {
                // 黑体系：hztxt / txt.shx 系列偏单线黑体，中文图纸最常见
                name.contains("hztxt") || name.contains("hei") || name.contains("gbcbig") ->
                    return pickCjk(bold) ?: (if (bold) sansBold else sans)

                // 宋/仿宋系
                name.contains("song") || name.contains("fs") || name.contains("st") ->
                    return pickCjk(bold) ?: (if (bold) serifBold else serif)

                // 等宽/工程字：romans / simplex / txt / monotxt
                name.contains("roman") || name.contains("simplex") || name.contains("mono") ->
                    return if (hasCjk) pickCjk(bold) ?: mono else if (bold) serifBold else serif

                name.contains("italic") -> return Typeface.create(serif, Typeface.ITALIC)
            }
        }
        if (big.isNotEmpty() && hasCjk) {
            return pickCjk(bold) ?: (if (bold) sansBold else sans)
        }
        return when {
            text.fontHint == 2 -> Typeface.create(serif, Typeface.ITALIC)
            text.fontHint == 1 -> if (bold) serifBold else serif
            hasCjk -> pickCjk(bold) ?: sans
            bold -> sansBold
            else -> null
        }
    }

    /**
     * 这个文字该不该走"单笔画矢量字"（Hershey）。
     *
     * 判据和 ODA 一致：STYLE 里写的是 SHX 笔画字体（romans / simplex / txt / mono /
     * iso / complex / italic / script），或者根本没指定字体（等于默认 txt.shx）；
     * 且内容全是 ASCII。含中文必须留给 TrueType——中文字库里没有笔画数据。
     */
    fun isStrokeFont(text: TextEntity): Boolean {
        if (text.content.isEmpty()) return false
        if (text.content.any { it.code in 0x2E80..0x9FFF || it.code in 0xF900..0xFAFF }) return false
        if (!HersheyStroke.supports(text.content)) return false
        val name = text.fontFile.lowercase().substringBeforeLast('.')
        if (name.isEmpty()) return true
        return SHX_FAMILIES.any { name.contains(it) }
    }

    private val SHX_FAMILIES = listOf(
        "roman", "simplex", "mono", "txt", "iso", "complex", "italic", "script", "gothic",
    )

    private fun pickCjk(bold: Boolean): Typeface? = if (bold) cjkBoldTypeface ?: cjkTypeface else cjkTypeface
}

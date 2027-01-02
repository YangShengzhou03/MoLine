package com.yangshengzhou.moline.ui.component

import android.graphics.Typeface
import com.yangshengzhou.moline.data.FontStore

/**
 * 内置 SHX 字体默认映射：源 SHX 名（大写）→ 打包字体文件名。
 *
 * 参考项目 HiCAD 的 SHX 笔画字形未随仓库提供，且 Android 无法运行其 Node 笔画解析器，
 * 故符号类 SHX 用打包的符号 TTF；西文与中文工程字体统一用打包的中文字体（仿宋）。
 * 全部来自 APK 内置字体，不使用系统字族（ADR-041）。用户在设置页自定义的映射优先于此表。
 */
val DEFAULT_FONT_MAP: Map<String, String> = mapOf(
    "TXT.SHX" to "simfang.ttf",
    "SIMPLEX.SHX" to "simfang.ttf",
    "ISOCPEUR.SHX" to "simfang.ttf",
    "ISOCP.SHX" to "simfang.ttf",
    "GBENOR.SHX" to "simfang.ttf",
    "GBCBIG.SHX" to "simfang.ttf",
    "HZTXT.SHX" to "simfang.ttf",
    "MONOTXT.SHX" to "simfang.ttf",
    "ROMANS.SHX" to "simfang.ttf",
    "ROMAND.SHX" to "simfang.ttf",
    "ROMANC.SHX" to "simfang.ttf",
    "ROMANT.SHX" to "simfang.ttf",
    "ITALICC.SHX" to "simfang.ttf",
    "ITALICT.SHX" to "simfang.ttf",
    "LTYPSHP.SHX" to "symbol_iso.ttf",
    "SYMISO.SHX" to "symbol_iso.ttf",
    "SYMASME.SHX" to "symbol_asme.ttf",
    "GDT.SHX" to "symbol_asme.ttf",
    "AMGDT.SHX" to "symbol_asme.ttf",
    "MOSTAMP.SHX" to "PviewSymbol.ttf",
)

/** 构建字体替换解析器：源字体名 → 目标 Typeface；未映射或无源字体名回退到打包默认字体。 */
fun buildFontResolver(
    store: FontStore,
    fontMap: Map<String, String>,
): (String) -> Typeface? = { file ->
    val key = file.trim().uppercase()
    val target = (fontMap[key] ?: DEFAULT_FONT_MAP[key])?.trim().orEmpty()
    if (target.isEmpty()) store.defaultTypeface() else store.typeface(target) ?: store.defaultTypeface()
}

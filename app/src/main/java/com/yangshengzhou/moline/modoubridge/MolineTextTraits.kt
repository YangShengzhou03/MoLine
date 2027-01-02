package com.yangshengzhou.moline.modoubridge

import android.graphics.Typeface
import com.yangshengzhou.moline.core.AciPalette
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.TextEntity
import com.yangshengzhou.moline.core.isTrueColor
import com.yangshengzhou.moline.core.trueColorRgb
import com.yangshengzhou.moline.modou.ModouTextStyle

/**
 * 文字样式桥：与几何实体同一套 ACI / 真彩 / 图层规则，保证线条与标注颜色一致。
 * 字体暂用系统默认（中文走系统字体），后续接 FontStore 的替换表时只改这一处。
 */
class MolineTextTraits(
    private val model: DrawingModel,
    private val whiteCanvas: Boolean = false,
    private val fontResolver: ((String) -> Typeface?)? = null,
    private val fallbackTypeface: Typeface? = null,
) : ModouTextStyle {

    private val ink: Int = if (whiteCanvas) INK_DEEP else 0xFFFFFFFF.toInt()

    override fun colorOf(text: TextEntity): Int {
        val code = text.colorIndex
        if (isTrueColor(code)) return 0xFF000000.toInt() or trueColorRgb(code)
        val layerAci = model.layers.getOrNull(text.layerIndex)?.colorIndex ?: 7
        val aci = if (code <= 0 || code == 256) layerAci else code
        return AciPalette.display(aci, whiteCanvas, ink)
    }

    override fun typefaceOf(text: TextEntity): Typeface? {
        val file = text.fontFile.trim()
        if (file.isNotEmpty()) {
            fontResolver?.invoke(file)?.let { return it }
        }
        return fallbackTypeface
    }

    private companion object {
        const val INK_DEEP = 0xFF1F2329.toInt()
    }
}

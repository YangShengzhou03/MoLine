package com.yangshengzhou.moline.modoubridge

import com.yangshengzhou.moline.core.AciPalette
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.isTrueColor
import com.yangshengzhou.moline.core.trueColorRgb
import com.yangshengzhou.moline.modou.LinetypeDash
import com.yangshengzhou.moline.modou.ModouStyleSource

/**
 * Moline → Modou 的样式桥：把既有的 ACI/真彩/图层规则翻译成引擎的 [com.yangshengzhou.moline.modou.Style]。
 * 引擎不认识 ACI，也不读图层设置；这两件事永远留在这层。
 */
class MolineTraits(
    private val model: DrawingModel,
    private val whiteCanvas: Boolean = false,
    private val lineWidthsEnabled: Boolean = true,
    private val dashesEnabled: Boolean = true,
) : ModouStyleSource {

    /** ACI 7/255 在两套底色下的墨线色（与既有画布一致：白底近黑，深底纯白）。 */
    private val ink: Int = if (whiteCanvas) INK_DEEP else 0xFFFFFFFF.toInt()

    override fun colorOf(entityIndex: Int): Int {
        val geometry = model.geometry
        val code = geometry.colorIndices[entityIndex]
        if (isTrueColor(code)) return 0xFF000000.toInt() or trueColorRgb(code)
        val layerAci = model.layers.getOrNull(geometry.layerOf(entityIndex))?.colorIndex ?: 7
        val aci = if (code <= 0 || code == 256) layerAci else code
        return AciPalette.display(aci, whiteCanvas, ink)
    }

    override fun widthWorldOf(entityIndex: Int): Float =
        if (!lineWidthsEnabled) 0f else model.geometry.lineWidths[entityIndex]

    override fun dashOf(entityIndex: Int): FloatArray? =
        if (!dashesEnabled) null else LinetypeDash.of(model, entityIndex)

    private companion object {
        const val INK_DEEP = 0xFF1F2329.toInt()
    }
}

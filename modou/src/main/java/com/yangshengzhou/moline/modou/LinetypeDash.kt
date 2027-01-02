package com.yangshengzhou.moline.modou

import com.yangshengzhou.moline.core.DrawingModel
import kotlin.math.abs

/**
 * 线型 → 虚线节奏（世界单位 `[on, off]`）。
 *
 * DWG/DXF 的 LTYPE 是一串正负交替的段长（正=实线段，负=空段，0=点），
 * GPU 侧只需要一个周期性的 on/off，故取前两段；点段按 0.01 世界单位近似，
 * 与既有 CPU 管线（DashPathEffect）的处理口径一致。
 */
object LinetypeDash {

    private const val MIN_SEGMENT = 0.01f

    fun of(model: DrawingModel, entityIndex: Int): FloatArray? {
        val id = model.geometry.linetypeOf(entityIndex)
        if (id <= 0 || id >= model.linetypes.size) return null
        val items = model.linetypes[id]
        if (items.size < 2) return null
        val on = abs(items[0]).takeIf { it.isFinite() && it > MIN_SEGMENT } ?: return null
        val off = abs(items[1]).takeIf { it.isFinite() && it > MIN_SEGMENT } ?: MIN_SEGMENT
        return floatArrayOf(on, off)
    }
}

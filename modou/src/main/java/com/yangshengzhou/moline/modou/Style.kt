package com.yangshengzhou.moline.modou

/**
 * 图元样式（对标 ODA 的 `OdGiSubEntityTraits`）。
 *
 * 一个图元的全部"外观"集中在这一个不可变对象里：颜色、线宽、虚线节奏。
 * 几何数据本身不含任何外观信息，渲染端按 [Style] 合批，同批一次 draw call。
 *
 * 线宽与虚线长度都用**世界单位**存储，由渲染端乘以当前缩放换算成像素，
 * 因此换缩放不需要重建显示列表——这是"丝滑"的第一条前提。
 */
data class Style(
    /** 0xAARRGGBB */
    val argb: Int,
    /** 线宽，世界单位；0 = 发丝线（屏幕上恒 1px） */
    val widthWorld: Float = 0f,
    /** 虚线段长，世界单位；<=0 表示实线 */
    val dashOnWorld: Float = 0f,
    /** 虚线间隔，世界单位 */
    val dashOffWorld: Float = 0f,
) {
    val dashed: Boolean get() = dashOnWorld > 0f && dashOffWorld > 0f

    val alpha: Int get() = (argb ushr 24) and 0xFF
}

/** 样式池：同一样式全场景只存一份，图元侧只保留下标（int），省内存也方便合批比较。 */
class StylePool {
    private val items = ArrayList<Style>(256)
    private val lookup = HashMap<Style, Int>(512)

    /**
     * 去重登记。并行构建时多个线程会同时登记（同一实体被多个格子读到也只会得到同一个 id），
     * 故整体加锁；命中路径先做无锁快查，热路径（样式已存在）几乎不受影响。
     */
    fun intern(style: Style): Int {
        lookup[style]?.let { return it }
        synchronized(this) {
            lookup[style]?.let { return it }
            val id = items.size
            items.add(style)
            lookup[style] = id
            return id
        }
    }

    operator fun get(id: Int): Style = items[id]

    val size: Int get() = items.size
}

package com.yangshengzhou.moline.engine

/**
 * 审图批注（世界坐标，随图纸缩放平移）。
 * [points] 扁平 x,y 序列：
 * - TYPE_CIRCLE：[cx, cy, rx, ry]（拖拽圆/椭圆圈选）
 * - TYPE_ARROW：[x1, y1, x2, y2]（起点 → 箭头端）
 * - TYPE_TEXT：[x, y]，[height] 为字高（世界单位）
 * - TYPE_INK：自由画笔顶点序列
 */
class Annotation(
    val type: Int,
    val points: FloatArray,
    val text: String = "",
    val height: Float = 0f,
) {
    companion object {
        const val TYPE_CIRCLE = 0
        const val TYPE_ARROW = 1
        const val TYPE_TEXT = 2
        const val TYPE_INK = 3
    }
}

/** 批注层状态容器：渲染线程只读快照，UI 线程整体替换 items。 */
class AnnotationLayer {
    @Volatile
    var items: List<Annotation> = emptyList()

    /** 正在拖拽绘制中的预览批注（松手提交后并入 items）。 */
    @Volatile
    var preview: Annotation? = null
}

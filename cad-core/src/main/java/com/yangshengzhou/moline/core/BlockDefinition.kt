package com.yangshengzhou.moline.core

/** 块定义：INSERT 递归展开的数据源。 */
data class BlockDefinition(
    val name: String,
    /** 块基点的世界坐标。 */
    val baseX: Float,
    val baseY: Float,
    /** 紧凑几何（与 DrawingModel 相同的布局，但独立成块，避免共享顶点数组）。 */
    val model: GeometryModel,
)

package com.yangshengzhou.moline.core

/**
 * 图纸布局（PaperSpace 页签）：标题栏、图框与标注常驻于布局空间。
 * 图层表 / 块定义 / 线型表与模型空间共享（DXF 语义），仅几何与 INSERT 独立。
 */
class LayoutPage(
    val name: String,
    val geometry: GeometryModel,
    val inserts: List<InsertRecord> = emptyList(),
    val bounds: BoundingBox,
) {
    /** 转为可渲染的 DrawingModel：共享宿主的图层 / 块 / 线型表，边界用布局自身包围盒。 */
    fun toModel(parent: DrawingModel): DrawingModel = DrawingModel(
        geometry = geometry,
        layers = parent.layers,
        blocks = parent.blocks,
        inserts = inserts,
        bounds = bounds,
        extBounds = null,
        skippedCount = parent.skippedCount,
        stats = parent.stats,
        linetypes = parent.linetypes,
    )
}

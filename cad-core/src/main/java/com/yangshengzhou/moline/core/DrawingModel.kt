package com.yangshengzhou.moline.core

/**
 * 图纸模型：几何 + 图层 + 块定义 + 全图包围盒 + 解析统计。
 * 解析完成后整体不可变。
 *
 * [bounds] 为视图适配用的有效范围：源文件声明了官方范围（DXF $EXTMIN/$EXTMAX）时
 * 取该值——工程图常含坐标远离主区的残留实体，顶点包围盒会把主内容压成一个点；
 * 无官方范围时回退为顶点包围盒。[extBounds] 保留原始声明值供展开与缓存链路传递。
 */
class DrawingModel(
    val geometry: GeometryModel,
    val layers: List<Layer>,
    val blocks: Map<String, BlockDefinition>,
    val inserts: List<InsertRecord> = emptyList(),
    val bounds: BoundingBox,
    val extBounds: BoundingBox? = null,
    val skippedCount: Int,
    val stats: ParseStats,
    /** 线型表：序号 → LTYPE dash/gap 原始段长（正=实线段，负=空段，0=点）；序号 0 恒为实线空表。 */
    val linetypes: List<FloatArray> = emptyList(),
    /** 图纸空间布局页签（PaperSpace）；空列表 = 该图纸无布局或未解析。 */
    val layouts: List<LayoutPage> = emptyList(),
) {
    val entityCount: Int get() = geometry.entityCount
    val textCount: Int get() = geometry.textEntities.size
}

data class ParseStats(
    val format: String,
    val durationMs: Long,
    val supportedCount: Int,
    val skippedCount: Int,
)

package com.yangshengzhou.moline.core

/**
 * INSERT（块引用）记录：实体序号 + 目标块名 + 插入变换。
 * MINSERT 阵列（组码 70/71 行列数、44/45 行列间距，间距在块局部坐标系、随插入旋转缩放）
 * 由 [BlockExpander] 在渲染前展开成实际几何。
 */
data class InsertRecord(
    val entityIndex: Int,
    val blockName: String,
    val x: Float,
    val y: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotation: Float,
    val rows: Int = 1,
    val cols: Int = 1,
    val rowSpacing: Float = 0f,
    val colSpacing: Float = 0f,
    /** 块引用携带的属性（ATTRIB）实例，按出现顺序；用于 BOM 提取。 */
    val attribs: List<Attrib> = emptyList(),
)

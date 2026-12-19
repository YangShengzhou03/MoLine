package com.yangshengzhou.moline.core

/** 文字实体。文字数量远少于几何实体，允许对象化。 */
data class TextEntity(
    /** 所属实体在紧凑布局中的序号；块展开文字无对应几何实体，为 -1。 */
    val entityIndex: Int,
    /** 图层序号。块展开文字取 INSERT 所在图层，故与 entityIndex 解耦。 */
    val layerIndex: Int,
    val content: String,
    val insertX: Float,
    val insertY: Float,
    /** 文字高度（世界单位）。 */
    val height: Float,
    /** 旋转角（弧度，图纸坐标系 Y 向上）。 */
    val rotation: Float,
    /** 对齐方式：0=左 1=中 2=右。 */
    val align: Int,
    val colorIndex: Int,
    /** 字宽因子，默认 1.0。 */
    val widthFactor: Float,
    /** 垂直对齐（TEXT 73 语义）：0=基线 1=底 2=中 3=顶。 */
    val verticalAlign: Int = 0,
    /** FIT/ALIGNED 两点拉伸的目标宽度（世界单位）；0 表示非拉伸文字。 */
    val fitWidth: Float = 0f,
    /** 倾斜变换量（textSkewX，负值向右倾）；0 = 直立。由 STYLE 表 50 组码换算。 */
    val obliqueSkew: Float = 0f,
    /** 字族提示：0 = 无衬线（默认），1 = 衬线（roman/serif 系字体），2 = 衬线斜体。 */
    val fontHint: Int = 0,
    /** STYLE 表原始字体文件名（如 romans.shx），供用户做字体替换；无样式时为空。 */
    val fontFile: String = "",
    /** STYLE 表大字体文件名（如 gbcbig.shx），配合主字体绘制汉字；无则空。 */
    val bigFontFile: String = "",
)

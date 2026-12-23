package com.yangshengzhou.moline.core

/**
 * 内部颜色编码约定（[GeometryModel.colorIndices] 与 [TextEntity.colorIndex] 共用）：
 * - `0` = BYBLOCK，`256` = BYLAYER，`1..255` = ACI 索引
 * - 带 [TRUE_COLOR_FLAG] 位 = 24 位真彩 RGB（低 24 位），用于 DXF 组码 420 / DWG 真彩
 */
const val TRUE_COLOR_FLAG: Int = 0x80000000.toInt()

/** 编码 24 位真彩 RGB；rgb 允许 0（真彩黑色）。 */
fun encodeTrueColor(rgb: Int): Int = TRUE_COLOR_FLAG or (rgb and 0xFFFFFF)

/** 是否为真彩色编码。 */
fun isTrueColor(color: Int): Boolean = (color and TRUE_COLOR_FLAG) != 0

/** 取真彩 RGB（0xRRGGBB）。 */
fun trueColorRgb(color: Int): Int = color and 0xFFFFFF

/** 是否为具体色：非 BYBLOCK(0) 且非 BYLAYER(256)；真彩编码恒为具体色。 */
fun isConcreteColor(color: Int): Boolean = color != 0 && color != 256

package com.yangshengzhou.moline.engine

/**
 * 一条已完成测量的记录：类型显示名 + 已格式化的结果文本。
 * 由查看页在测量结束时写入，供测量报告（PDF）导出与界面回看。
 */
data class MeasureRecord(
    val typeLabel: String,
    val valueText: String,
)

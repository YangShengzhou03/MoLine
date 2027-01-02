package com.yangshengzhou.moline.modou

/** 引擎运行指标快照，供调试面板与验收指标展示。 */
data class ModouStats(
    val entities: Int,
    val tiles: Int,
    val segments: Long,
    val poolBytes: Long,
    val buildMillis: Long,
    val readyRatio: Float,
)

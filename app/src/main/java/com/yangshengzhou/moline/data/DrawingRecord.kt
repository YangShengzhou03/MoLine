package com.yangshengzhou.moline.data

/** 图纸库条目：一份被打开过或收藏的图纸。 */
data class DrawingRecord(
    val uri: String,
    val name: String,
    val lastOpened: Long,
    val favorite: Boolean = false,
)

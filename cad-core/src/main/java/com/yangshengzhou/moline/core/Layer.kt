package com.yangshengzhou.moline.core

/** 图层元数据（紧凑几何布局中的 layers 表）。 */
data class Layer(
    val index: Int,
    val name: String,
    val colorIndex: Int,
    val isFrozen: Boolean = false,
)

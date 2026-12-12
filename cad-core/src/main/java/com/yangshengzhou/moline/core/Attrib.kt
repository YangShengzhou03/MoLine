package com.yangshengzhou.moline.core

/**
 * 块属性（ATTRIB 实例）：挂在其所属 [InsertRecord] 上，用于 BOM 提取与属性核对。
 * 坐标为块引用局部坐标（与 INSERT 的缩放/旋转一致），渲染层按需变换。
 */
data class Attrib(
    val tag: String,
    val value: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val height: Float = 0f,
    val rotation: Float = 0f,
    /** 组码 70 第 1 位（2）：不可见属性；BOM 提取仍纳入。 */
    val invisible: Boolean = false,
)

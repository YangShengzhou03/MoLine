package com.yangshengzhou.moline.core

/** 实体类型编码，与紧凑几何布局的 typeCodes 数组对应。 */
enum class EntityType(val code: Int) {
    LINE(0),
    LWPOLYLINE(1),
    POLYLINE(2),
    CIRCLE(3),
    ARC(4),
    TEXT(5),
    MTEXT(6),
    INSERT(7),
    ELLIPSE(8),
    SPLINE(9),
    SOLID(10),
    POINT(11),
    /** 填充：外环为顶点，全部环登记在 GeometryModel.hatchLoops，渲染按 EVEN_ODD 填充。 */
    HATCH(12),
    UNKNOWN(255);

    companion object {
        fun fromCode(code: Int): EntityType = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

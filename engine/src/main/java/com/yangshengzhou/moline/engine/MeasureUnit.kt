package com.yangshengzhou.moline.engine

/** 长度显示单位（ADR-016）。假设图纸单位为毫米。 */
enum class MeasureUnit {
    MM,
    CM,
    M,
    IN,
    ;

    companion object {
        fun fromName(name: String?): MeasureUnit =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: MM
    }
}

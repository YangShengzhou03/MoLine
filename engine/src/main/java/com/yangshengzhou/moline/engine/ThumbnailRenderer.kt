package com.yangshengzhou.moline.engine

import android.graphics.Bitmap
import android.graphics.Typeface
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.GeometryModel
import java.util.Arrays

/**
 * 列表缩略图渲染：复用导出管线 [ExportRenderer]，按几何包围盒自适应视图。
 * 供首页 / 收藏 / 搜索结果的文件卡片展示真实图纸预览，替代统一灰色占位图。
 */
object ThumbnailRenderer {

    /** 渲染固定尺寸的缩略图；无可见几何时返回 null。 */
    fun render(
        model: DrawingModel,
        width: Int = 360,
        height: Int = 270,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
    ): Bitmap? {
        val bounds = robustBoundsOf(model.geometry) ?: return null
        val vm = ViewMatrix()
        vm.viewWidth = width.toFloat()
        vm.viewHeight = height.toFloat()
        vm.fitToView(bounds, width.toFloat(), height.toFloat())
        // 缩略图走 LOD 抽稀：小尺寸预览无需全量实体，保证列表滑动流畅
        return ExportRenderer.render(
            width, height, 1, model, vm, emptySet(),
            fontResolver = fontResolver,
            fallbackTypeface = fallbackTypeface,
            fullDetail = false,
            // 缩略图底固定纯黑，与列表黑底容器无缝、不随主题变化
            background = 0xFF000000.toInt(),
        )
    }
}

/** 按实体包围盒坐标的 1%/99% 分位求范围，抗离群点；无有效实体返回 null。 */
internal fun robustBoundsOf(g: GeometryModel): BoundingBox? {
    val n = g.entityCount
    if (n == 0) return null
    val minXs = FloatArray(n)
    val maxXs = FloatArray(n)
    val minYs = FloatArray(n)
    val maxYs = FloatArray(n)
    var c = 0
    for (i in 0 until n) {
        val b = g.boundsOf(i)
        if (b.minX > b.maxX) continue
        minXs[c] = b.minX
        maxXs[c] = b.maxX
        minYs[c] = b.minY
        maxYs[c] = b.maxY
        c++
    }
    if (c == 0) return null
    Arrays.sort(minXs, 0, c)
    Arrays.sort(maxXs, 0, c)
    Arrays.sort(minYs, 0, c)
    Arrays.sort(maxYs, 0, c)
    val lo = ((c - 1) * 0.01f).toInt().coerceIn(0, c - 1)
    val hi = ((c - 1) * 0.99f).toInt().coerceIn(0, c - 1)
    return BoundingBox(minXs[lo], minYs[lo], maxXs[hi], maxYs[hi])
}

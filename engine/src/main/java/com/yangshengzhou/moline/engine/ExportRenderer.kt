package com.yangshengzhou.moline.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import com.yangshengzhou.moline.core.DrawingModel

/**
 * 离屏导出当前视图为 PNG 位图（ADR-014）。
 * 复用 [RenderPipeline]，按倍率放大分辨率；不含测量/选中覆盖层。
 */
object ExportRenderer {

    /** 最长边上限，防 OOM。 */
    const val MAX_EDGE = 4096

    fun render(
        viewWidth: Int,
        viewHeight: Int,
        factor: Int,
        model: DrawingModel,
        vm: ViewMatrix,
        hidden: Set<Int>,
        annotations: AnnotationLayer? = null,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
        textScaleFactor: Float = 1f,
        fullDetail: Boolean = true,
        background: Int = 0,
    ): Bitmap? {
        if (viewWidth <= 0 || viewHeight <= 0) return null
        val f = actualFactor(viewWidth, viewHeight, factor)
        val w = viewWidth * f
        val h = viewHeight * f
        return try {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) ?: return null
            val canvas = Canvas(bitmap)
            canvas.scale(f.toFloat(), f.toFloat())
            val pipeline = RenderPipeline(vm.copy())
            // 出图关闭 LOD 抽稀：缩远视图下同样要拿到完整实体与文字，而不是粗线框；
            // 缩略图等小尺寸预览仍走 LOD，避免全量绘制拖慢列表
            pipeline.exportMode = fullDetail
            pipeline.fontResolver = fontResolver
            pipeline.fallbackTypeface = fallbackTypeface
            pipeline.textScaleFactor = textScaleFactor
            pipeline.backgroundOverride = background
            pipeline.setModel(model)
            pipeline.setLayerFilter(hidden)
            pipeline.annotations = annotations
            pipeline.draw(canvas)
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** 计算实际可用倍率（受 [MAX_EDGE] 限制）。 */
    private fun actualFactor(viewWidth: Int, viewHeight: Int, factor: Int): Int {
        val base = factor.coerceIn(1, 3)
        val maxEdge = maxOf(viewWidth, viewHeight) * base
        if (maxEdge <= MAX_EDGE) return base
        val scale = MAX_EDGE / maxOf(viewWidth, viewHeight)
        return scale.coerceAtLeast(1)
    }
}

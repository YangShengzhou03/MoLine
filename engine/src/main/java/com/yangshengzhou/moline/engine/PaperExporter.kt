package com.yangshengzhou.moline.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import com.yangshengzhou.moline.core.DrawingModel

/**
 * 纸张出图：按选定纸张（A0~A4）与比例（1:N）把图纸渲染到纸面，
 * 以当前视图中心为出图中心，超出纸张部分裁切。PNG 为栅格、PDF 为矢量。
 *
 * 约定：图纸单位为毫米；比例 1:N 表示纸上 1 mm 对应图纸 N mm。
 * 渲染复用 [RenderPipeline]（白底墨线，贴近打印观感），并带上当前批注层。
 */
object PaperExporter {

    /** 标准纸张尺寸（毫米，短边 × 长边）。 */
    enum class PaperSize(val widthMm: Float, val heightMm: Float) {
        A4(210f, 297f),
        A3(297f, 420f),
        A2(420f, 594f),
        A1(594f, 841f),
        A0(841f, 1189f),
    }

    /** PNG 总像素上限，防 OOM（等比降采样）。 */
    private const val MAX_PIXELS = 16_000_000L

    /** 毫米 → 像素。 */
    private fun mmToPx(mm: Float, dpi: Int): Float = mm * dpi / 25.4f

    /**
     * 把整张图适配到一页纸上并渲染为 PNG（不按 1:N 出图，纯"整图缩放到纸面"）。
     * 用于「图纸转图片」这类交付场景：图纸单位可能是毫米、也可能是无单位模型坐标，
     * 只有按包围盒适配才能保证内容完整、不出界。
     */
    fun renderFitPng(
        model: DrawingModel,
        paper: PaperSize,
        dpi: Int,
        hidden: Set<Int>,
        annotations: AnnotationLayer? = null,
        landscape: Boolean = false,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
    ): Bitmap? {
        val bounds = model.bounds
        if (!bounds.width.isFinite() || !bounds.height.isFinite()) return null
        if (bounds.width <= 0f || bounds.height <= 0f) return null
        val pageMm = pageSizeMm(paper, landscape)
        if (dpi <= 0) return null
        var w = mmToPx(pageMm.first, dpi).toInt()
        var h = mmToPx(pageMm.second, dpi).toInt()
        if (w <= 0 || h <= 0) return null
        val pixels = w.toLong() * h.toLong()
        if (pixels > MAX_PIXELS) {
            val k = kotlin.math.sqrt(MAX_PIXELS.toDouble() / pixels.toDouble()).toFloat()
            w = (w * k).toInt().coerceAtLeast(1)
            h = (h * k).toInt().coerceAtLeast(1)
        }
        return try {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) ?: return null
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val vm = ViewMatrix().apply {
                fitToView(
                    com.yangshengzhou.moline.core.BoundingBox(
                        bounds.minX,
                        bounds.minY,
                        bounds.maxX,
                        bounds.maxY,
                    ),
                    w.toFloat(),
                    h.toFloat(),
                )
            }
            val pipeline = RenderPipeline(vm)
            pipeline.canvasMode = RenderPipeline.CANVAS_WHITE
            pipeline.exportMode = true
            pipeline.fontResolver = fontResolver
            pipeline.fallbackTypeface = fallbackTypeface
            pipeline.setModel(model)
            pipeline.setLayerFilter(hidden)
            pipeline.annotations = annotations
            pipeline.draw(canvas)
            bitmap
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 纸张实际尺寸（横向时交换宽高）。
     */
    private fun pageSizeMm(paper: PaperSize, landscape: Boolean): Pair<Float, Float> =
        if (landscape) paper.heightMm to paper.widthMm else paper.widthMm to paper.heightMm
}

package com.yangshengzhou.moline.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.yangshengzhou.moline.core.DrawingModel
import java.io.ByteArrayOutputStream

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

    /** 毫米 → 点（1 pt = 1/72 inch）。 */
    private const val POINTS_PER_MM = 72f / 25.4f

    /** 毫米 → 像素。 */
    private fun mmToPx(mm: Float, dpi: Int): Float = mm * dpi / 25.4f

    /**
     * 渲染为 PNG 位图。失败（空图纸 / OOM / 异常）返回 null。
     * @param scale 比例分母 N（1:N）
     * @param dpi 栅格分辨率
     */
    fun renderPng(
        model: DrawingModel,
        paper: PaperSize,
        scale: Int,
        dpi: Int,
        centerX: Float,
        centerY: Float,
        hidden: Set<Int>,
        annotations: AnnotationLayer? = null,
        landscape: Boolean = false,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
    ): Bitmap? {
        val pageMm = pageSizeMm(paper, landscape)
        val pxPerMm = dpi / 25.4f
        if (pxPerMm <= 0f) return null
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
            val vm = paperViewMatrix(pageMm.first, pageMm.second, pxPerMm, scale, centerX, centerY)
            val pipeline = RenderPipeline(vm)
            pipeline.canvasMode = RenderPipeline.CANVAS_WHITE
            // 出图不区分屏幕 LOD：小比例（如 1:100）下屏幕阈值会丢弃实体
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
     * 渲染为 PDF 字节。失败返回 null。页面尺寸按纸张（点），矢量绘制无损缩放。
     * @param scale 比例分母 N（1:N）
     */
    fun exportPdf(
        model: DrawingModel,
        paper: PaperSize,
        scale: Int,
        centerX: Float,
        centerY: Float,
        hidden: Set<Int>,
        annotations: AnnotationLayer? = null,
        landscape: Boolean = false,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
    ): ByteArray? {
        val pageMm = pageSizeMm(paper, landscape)
        val pageW = (pageMm.first * POINTS_PER_MM).toInt().coerceAtLeast(1)
        val pageH = (pageMm.second * POINTS_PER_MM).toInt().coerceAtLeast(1)
        val doc = PdfDocument()
        return try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            canvas.save()
            // 以毫米为绘图单位，再整体缩放到点
            canvas.scale(POINTS_PER_MM, POINTS_PER_MM)
            val vm = paperViewMatrix(pageMm.first, pageMm.second, 1f, scale, centerX, centerY)
            val pipeline = RenderPipeline(vm)
            pipeline.canvasMode = RenderPipeline.CANVAS_WHITE
            // 出图不区分屏幕 LOD：小比例（如 1:100）下屏幕阈值会丢弃实体
            pipeline.exportMode = true
            pipeline.fontResolver = fontResolver
            pipeline.fallbackTypeface = fallbackTypeface
            pipeline.setModel(model)
            pipeline.setLayerFilter(hidden)
            pipeline.annotations = annotations
            pipeline.draw(canvas)
            canvas.restore()
            doc.finishPage(page)
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            out.toByteArray()
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { doc.close() }
        }
    }

    /** 纸张实际尺寸（横向时交换宽高）。 */
    private fun pageSizeMm(paper: PaperSize, landscape: Boolean): Pair<Float, Float> =
        if (landscape) paper.heightMm to paper.widthMm else paper.widthMm to paper.heightMm

    /**
     * 纸面视图矩阵：视图尺寸 = 纸张 × 单位换算，缩放 = 单位换算 / N，
     * 使纸张恰好表示 paperMm × N 的世界范围，并把 (centerX, centerY) 对准纸面中心。
     */
    private fun paperViewMatrix(
        pageMmW: Float,
        pageMmH: Float,
        unitPerMm: Float,
        scale: Int,
        centerX: Float,
        centerY: Float,
    ): ViewMatrix {
        val n = scale.coerceAtLeast(1).toFloat()
        val vm = ViewMatrix()
        vm.viewWidth = pageMmW * unitPerMm
        vm.viewHeight = pageMmH * unitPerMm
        vm.scale = unitPerMm / n
        vm.baseScale = vm.scale
        vm.translateX = vm.viewWidth / 2f - centerX * vm.scale
        vm.translateY = vm.viewHeight / 2f + centerY * vm.scale
        return vm
    }
}

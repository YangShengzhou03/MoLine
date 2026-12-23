package com.yangshengzhou.moline.engine

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.util.Log
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import java.io.ByteArrayOutputStream

/**
 * 图纸导出为 PDF（ADR-034）：使用框架自带 [PdfDocument]，零第三方依赖（项目红线）。
 * 页面按图纸包围盒长宽比自动选 A4 横/竖向，图纸按包围盒适配并居中（留白由适配系数提供），
 * 复用 [RenderPipeline] 矢量绘制（PDF 内为矢量路径，无损缩放），不含测量/选中覆盖层。
 */
object PdfExporter {

    /** A4 短边/长边（点，1pt = 1/72 inch）。 */
    private const val A4_SHORT = 595
    private const val A4_LONG = 842

    /**
     * 渲染整张图纸为 PDF 字节。失败（空视图/异常）返回 null。
     * 在 IO/Default 线程调用；图层过滤与屏幕导出一致。
     */
    fun export(
        model: DrawingModel,
        hidden: Set<Int>,
        annotations: AnnotationLayer? = null,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
        textScaleFactor: Float = 1f,
    ): ByteArray? {
        val bounds = model.bounds
        val w = bounds.width
        val h = bounds.height
        if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return null

        // 图纸更宽则用横向 A4，否则竖向
        val pageWidth = if (w >= h) A4_LONG else A4_SHORT
        val pageHeight = if (w >= h) A4_SHORT else A4_LONG

        val doc = PdfDocument()
        return try {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            // 视图矩阵：视口 = 页面尺寸，按包围盒适配（fitToView 自带 0.9 留白系数）
            val vm = ViewMatrix().apply {
                fitToView(
                    BoundingBox(bounds.minX, bounds.minY, bounds.maxX, bounds.maxY),
                    pageWidth.toFloat(),
                    pageHeight.toFloat(),
                )
            }
            val pipeline = RenderPipeline(vm)
            // PDF 面向打印存档：固定白底墨线、无网格（ADR-048）；导出关闭 LOD 抽稀，
            // 否则整图适配页面时缩远层级会跳过绝大多数实体与文字，只剩粗线框
            pipeline.canvasMode = RenderPipeline.CANVAS_WHITE
            pipeline.exportMode = true
            pipeline.fontResolver = fontResolver
            pipeline.fallbackTypeface = fallbackTypeface
            pipeline.textScaleFactor = textScaleFactor
            pipeline.setModel(model)
            pipeline.setLayerFilter(hidden)
            pipeline.annotations = annotations
            pipeline.draw(canvas)

            doc.finishPage(page)
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            out.toByteArray()
        } catch (e: Exception) {
            Log.w("PdfExporter", "export failed", e)
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            runCatching { doc.close() }
        }
    }
}

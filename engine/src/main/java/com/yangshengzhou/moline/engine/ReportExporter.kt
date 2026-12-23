package com.yangshengzhou.moline.engine

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.util.Log
import com.yangshengzhou.moline.core.DrawingModel
import java.io.ByteArrayOutputStream

/**
 * 测量报告导出为 PDF：第 1 页为整图矢量墨线（复用 [RenderPipeline]），
 * 其后每页列出已完成的测量记录（类型 + 结果）。零第三方依赖（项目红线）。
 * 与 [PdfExporter] 一致：固定白底、无网格，不含批注外的覆盖层。
 */
object ReportExporter {

    private const val A4_SHORT = 595
    private const val A4_LONG = 842
    private const val MARGIN = 36f
    private const val LINE_GAP = 46f

    /**
     * 渲染测量报告为 PDF 字节。[title] 为报告标题（由上层传入本地化文案）。
     * 无测量记录时仅输出图纸页。失败（空视图 / 异常 / OOM）返回 null。
     */
    fun export(
        model: DrawingModel,
        records: List<MeasureRecord>,
        title: String,
        hidden: Set<Int> = emptySet(),
        annotations: AnnotationLayer? = null,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
    ): ByteArray? {
        val bounds = model.bounds
        val w = bounds.width
        val h = bounds.height
        if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return null

        val pageWidth = if (w >= h) A4_LONG else A4_SHORT
        val pageHeight = if (w >= h) A4_SHORT else A4_LONG

        val doc = PdfDocument()
        return try {
            // 第 1 页：整图（含批注）
            val page = doc.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create(),
            )
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            val vm = ViewMatrix().apply {
                fitToView(bounds, pageWidth.toFloat(), pageHeight.toFloat())
            }
            val pipeline = RenderPipeline(vm)
            pipeline.canvasMode = RenderPipeline.CANVAS_WHITE
            // 整图页同样关闭 LOD，避免缩远后实体被抽稀
            pipeline.exportMode = true
            pipeline.fontResolver = fontResolver
            pipeline.fallbackTypeface = fallbackTypeface
            pipeline.setModel(model)
            pipeline.setLayerFilter(hidden)
            pipeline.annotations = annotations
            pipeline.draw(canvas)
            doc.finishPage(page)

            if (records.isNotEmpty()) {
                appendRecordPages(doc, records, title, pageWidth, pageHeight, fallbackTypeface)
            }

            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            out.toByteArray()
        } catch (e: Exception) {
            Log.w("ReportExporter", "export failed", e)
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            runCatching { doc.close() }
        }
    }

    /** 追加测量记录页：标题 + 逐条记录，超出页高自动续页。 */
    private fun appendRecordPages(
        doc: PdfDocument,
        records: List<MeasureRecord>,
        title: String,
        pageWidth: Int,
        pageHeight: Int,
        fallbackTypeface: Typeface?,
    ) {
        val text = Paint().apply {
            color = Color.BLACK
            isAntiAlias = true
            textSize = 13f
            typeface = fallbackTypeface
        }
        val head = Paint(text).apply { textSize = 20f; isFakeBoldText = true }

        var pageNo = 1
        var current: PdfDocument.Page? = null
        var y = 0f

        fun startPage() {
            current?.let { doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create(),
            )
            current = p
            p.canvas.drawColor(Color.WHITE)
            y = MARGIN + 18f
        }

        startPage()
        current!!.canvas.drawText(title, MARGIN, y, head)
        y += 34f
        for ((i, r) in records.withIndex()) {
            if (y > pageHeight - MARGIN) startPage()
            val c = current!!.canvas
            c.drawText("${i + 1}. ${r.typeLabel}", MARGIN, y, text)
            c.drawText(r.valueText, MARGIN, y + 18f, text)
            y += LINE_GAP
        }
        current?.let { doc.finishPage(it) }
    }
}

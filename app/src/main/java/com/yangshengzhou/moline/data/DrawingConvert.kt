package com.yangshengzhou.moline.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.engine.PaperExporter
import com.yangshengzhou.moline.engine.PdfExporter
import com.yangshengzhou.moline.oda.OdaKernel
import com.yangshengzhou.moline.oda.OdaOffscreen
import com.yangshengzhou.moline.parser.ParseSupport
import com.yangshengzhou.moline.parser.ParserClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * 图纸转换：把任意来源的 DWG / DXF 直接渲染成可交付的 PDF 或 PNG。
 *
 * 与查看页导出共用同一套渲染器（[PdfExporter] / [PaperExporter]），所以转换结果
 * 和「打开图纸再导出」完全一致：白底墨线、矢量、带图层过滤。
 * DXF / PLT / NC / PTS 走这条自研链路；DWG 没有几何模型，改由看图内核出位图后贴成整页 PDF。
 * 全程本机完成，输出落到系统「下载」目录（Android 10+ 走 MediaStore，无需任何权限）。
 */
object DrawingConvert {

    enum class Target(val mime: String, val ext: String, val dpi: Int = PNG_DPI) {
        /** DWG 没有几何模型，PDF 也是按 dpi 光栅化后整页贴图，dpi 不能为 0。 */
        PDF("application/pdf", "pdf", PNG_DPI),
        PNG("image/png", "png"),
        /** 高清 PNG：同一渲染链路，分辨率提到 288dpi，供打印与放大查看。 */
        PNG_HD("image/png", "png", 288),
    }

    sealed interface Outcome {
        data class Saved(val uri: Uri, val displayName: String, val mime: String) : Outcome
        /** 本机处理器无法运行看图内核，DWG 只能查看不能转换。 */
        data object Unsupported : Outcome
        data object ParseFailed : Outcome
        data object RenderFailed : Outcome
        data object SaveFailed : Outcome
    }

    /** PNG 栅格分辨率：192dpi ≈ A4 约 1600×2260，够打印也够发微信。 */
    private const val PNG_DPI = 192

    /** 横向 A4 的 pt 尺寸：DWG 拿不到图幅，统一按这个画幅出图。 */
    private const val PAPER_W_PT = 842f
    private const val PAPER_H_PT = 595f

    /**
     * 读取 → 解析 → 渲染 → 保存。必须在 IO 线程调用。
     * @param name 展示名（含扩展名），用于推导输出文件名
     */
    fun convert(
        context: Context,
        source: Uri,
        name: String,
        target: Target,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
        hidden: Set<Int> = emptySet(),
    ): Outcome {
        val snapshot = if (FileSupport.hasFreshSnapshot(context, source)) {
            FileSupport.snapshotFile(context, source)
        } else {
            FileSupport.copyUriToFile(context, source)
        } ?: return Outcome.ParseFailed

        val fileName = outputFileName(name, target)

        val payload: ByteArray = if (ParseSupport.formatOf(snapshot) == "DWG") {
            if (!OdaKernel.abiSupported) return Outcome.Unsupported
            dwgPayload(context, snapshot.absolutePath, target)
        } else {
            val model: DrawingModel = ParserClient(context).parse(snapshot.absolutePath)
                ?: return Outcome.ParseFailed
            modelPayload(model, target, fontResolver, fallbackTypeface, hidden)
        } ?: return Outcome.RenderFailed

        val uri = saveToDownloads(context, fileName, target.mime, payload)
            ?: return Outcome.SaveFailed
        return Outcome.Saved(uri, fileName, target.mime)
    }

    /**
     * ODA 看图页直接导出正在看的 DWG：文件已经是本地快照，跳过复制，直接内核离屏出图。
     * 必须在 IO 线程调用。
     */
    fun convertFile(context: Context, file: File, name: String, target: Target): Outcome {
        if (!file.exists()) return Outcome.ParseFailed
        if (!OdaKernel.abiSupported) return Outcome.Unsupported
        val fileName = outputFileName(name, target)
        val payload = dwgPayload(context, file.absolutePath, target) ?: return Outcome.RenderFailed
        val uri = saveToDownloads(context, fileName, target.mime, payload) ?: return Outcome.SaveFailed
        return Outcome.Saved(uri, fileName, target.mime)
    }

    /**
     * 查看页里正在看的图纸直接导出：跳过读取与解析，用当前模型与图层状态出图。
     * 必须在 IO 线程调用。
     */
    fun convertModel(
        context: Context,
        model: DrawingModel,
        name: String,
        target: Target,
        fontResolver: ((String) -> Typeface?)? = null,
        fallbackTypeface: Typeface? = null,
        hidden: Set<Int> = emptySet(),
    ): Outcome {
        val payload = modelPayload(model, target, fontResolver, fallbackTypeface, hidden)
            ?: return Outcome.RenderFailed
        val fileName = outputFileName(name, target)
        val uri = saveToDownloads(context, fileName, target.mime, payload)
            ?: return Outcome.SaveFailed
        return Outcome.Saved(uri, fileName, target.mime)
    }

    /** 输出文件名：高清版加 -hd 后缀，避免与普通 PNG 同名互相覆盖。 */
    private fun outputFileName(name: String, target: Target): String {
        val baseName = name.substringBeforeLast('.').ifBlank { "drawing" }
        val suffix = if (target == Target.PNG_HD) "-hd" else ""
        return "$baseName$suffix.${target.ext}"
    }

    /** 有几何模型：走自研渲染器，PDF 保矢量、PNG 保清晰。 */
    private fun modelPayload(
        model: DrawingModel,
        target: Target,
        fontResolver: ((String) -> Typeface?)?,
        fallbackTypeface: Typeface?,
        hidden: Set<Int>,
    ): ByteArray? = when (target) {
        Target.PDF -> PdfExporter.export(
            model = model,
            hidden = hidden,
            annotations = null,
            fontResolver = fontResolver,
            fallbackTypeface = fallbackTypeface,
            textScaleFactor = 1f,
        )

        Target.PNG, Target.PNG_HD -> {
            val bounds = model.bounds
            val bitmap = PaperExporter.renderFitPng(
                model = model,
                paper = PaperExporter.PaperSize.A4,
                dpi = target.dpi,
                hidden = hidden,
                annotations = null,
                landscape = bounds.width >= bounds.height,
                fontResolver = fontResolver,
                fallbackTypeface = fallbackTypeface,
            ) ?: return null
            val bytes = bitmap.toPngBytes()
            bitmap.recycle()
            bytes
        }
    }

    /** DWG 只有内核位图：先按目标分辨率离屏出图，PDF 里再铺成整页。 */
    private fun dwgPayload(context: Context, path: String, target: Target): ByteArray? {
        val width = (PAPER_W_PT / 72f * target.dpi).roundToInt()
        val height = (PAPER_H_PT / 72f * target.dpi).roundToInt()
        // 导出要拿内核锁，看图页可能正占着，等 60 秒而不是直接失败
        val rendered = OdaOffscreen.render(context, path, width, height, waitSeconds = 60)
            ?: return null
        // 内核出图背景透明，交付文件统一压白底，避免在深色相册里看不见线条
        val bitmap = rendered.flattenOnWhite()
        rendered.recycle()
        val bytes = when (target) {
            Target.PDF -> bitmap.toPdfBytes()
            Target.PNG, Target.PNG_HD -> bitmap.toPngBytes()
        }
        bitmap.recycle()
        return bytes
    }

    private fun Bitmap.flattenOnWhite(): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(this, 0f, 0f, null)
        return out
    }

    /** 位图铺满横向 A4：PDF 里没有矢量数据，只能整页贴图。 */
    private fun Bitmap.toPdfBytes(): ByteArray? = runCatching {
        val document = PdfDocument()
        try {
            val info = PdfDocument.PageInfo.Builder(
                PAPER_W_PT.roundToInt(),
                PAPER_H_PT.roundToInt(),
                1,
            ).create()
            val page = document.startPage(info)
            page.canvas.drawBitmap(
                this,
                null,
                RectF(0f, 0f, PAPER_W_PT, PAPER_H_PT),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            document.finishPage(page)
            ByteArrayOutputStream().use { out ->
                document.writeTo(out)
                out.toByteArray()
            }
        } finally {
            document.close()
        }
    }.getOrNull()

    private fun Bitmap.toPngBytes(): ByteArray? = runCatching {
        ByteArrayOutputStream().use { out ->
            compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }.getOrNull()

    /**
     * 写入系统下载目录。Android 10 及以上用 MediaStore（零权限）；
     * 更低版本没有免权限的公共下载目录，退回应用自己的 Downloads 目录。
     */
    private fun saveToDownloads(
        context: Context,
        fileName: String,
        mime: String,
        payload: ByteArray,
    ): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload)
            } ?: return null
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            val file = File(dir, fileName)
            file.outputStream().use { out: OutputStream -> out.write(payload) }
            Uri.fromFile(file)
        }
    }.getOrNull()
}

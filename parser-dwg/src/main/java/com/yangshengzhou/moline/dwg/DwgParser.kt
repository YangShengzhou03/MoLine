package com.yangshengzhou.moline.dwg

import android.util.Log
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.dwg.jni.DwgBridge
import com.yangshengzhou.moline.dxf.DxfParser
import java.io.File

/**
 * DWG 解析器：LibreDWG（NDK/JNI，见 ADR-002）在 native 侧解码 DWG 并输出 DXF，
 * Java 侧复用 DxfParser 建模，从而统一 DXF/DWG 两条入口的几何、图层、块与文字语义。
 * 中间 DXF 的字符串按 DWG 的 $DWGCODEPAGE 编码（如 ANSI_936=GBK），需按该代码页解码。
 *
 * @param tempDir 存放中间 DXF 的目录（通常为 cacheDir）。
 */
class DwgParser(private val tempDir: File) {

    fun parse(path: String): DrawingModel? {
        val src = File(path)
        if (!src.exists()) return null
        val out = File.createTempFile("leafcad_", ".dxf", tempDir)
        try {
            val err = DwgBridge.nativeConvert(src.absolutePath, out.absolutePath)
            if (!out.exists() || out.length() == 0L) {
                Log.e(TAG, "native convert failed: $err, no output")
                return null
            }
            // 非致命错误位（缺段/未识别自定义对象）下 DXF 通常已写出可解析内容，
            // 只要输出非空就继续建模，避免整图被丢弃。
            if (err != 0) Log.w(TAG, "native convert with warnings: $err")
            Log.i(TAG, "dxf ${out.length()} bytes")
            // LibreDWG 按 DWG 的 $DWGCODEPAGE 原样输出字符串（如 ANSI_936=GBK），
            // 不能按 UTF-8 解码，否则中文变乱码。流式读取，避免整份 DXF 进内存。
            return DxfParser(out, DxfParser.detectCharset(out)).parse()
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "native lib unavailable", e)
            return null
        } catch (e: Exception) {
            Log.e(TAG, "parse failed", e)
            return null
        } finally {
            // 无论成功、失败还是抛异常都释放 native 句柄，避免泄漏
            runCatching { DwgBridge.nativeClose() }
            out.delete()
        }
    }

    private companion object {
        const val TAG = "Moline/DWG"
    }
}

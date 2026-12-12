package com.yangshengzhou.moline.dwg

import android.util.Log
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.dwg.jni.DwgBridge
import com.yangshengzhou.moline.dxf.DxfParser
import java.io.File
import java.nio.charset.Charset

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
        var needClose = false
        try {
            val err = DwgBridge.nativeConvert(src.absolutePath, out.absolutePath)
            if (err != 0) {
                Log.e(TAG, "native convert failed: $err")
                return null
            }
            needClose = true
            if (!out.exists() || out.length() == 0L) {
                Log.e(TAG, "native produced no output")
                return null
            }
            // LibreDWG 按 DWG 的 $DWGCODEPAGE 原样输出字符串（如 ANSI_936=GBK），
            // 不能按 UTF-8 解码，否则中文变乱码。
            val raw = out.readBytes()
            return DxfParser(String(raw, detectCharset(raw))).parse()
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "native lib unavailable", e)
            return null
        } catch (e: Exception) {
            Log.e(TAG, "parse failed", e)
            return null
        } finally {
            // 无论解析成功或抛异常都释放 native 句柄，避免泄漏
            if (needClose) runCatching { DwgBridge.nativeClose() }
            out.delete()
        }
    }

    private fun detectCharset(bytes: ByteArray): Charset {
        // R2007+ 的 DWG 内部字符串为 UTF-16，LibreDWG 输出 DXF 时直接写 UTF-8，
        // 但 $DWGCODEPAGE 可能仍填 ANSI_936；若整文件是合法 UTF-8 且含非 ASCII，
        // 优先按 UTF-8 解码，避免按码页二次解码成乱码。
        if (isStrictUtf8WithNonAscii(bytes)) return Charsets.UTF_8
        val head = String(bytes, 0, minOf(bytes.size, 64 * 1024), Charsets.US_ASCII)
        val m = Regex("\\${'$'}DWGCODEPAGE\\s*\\r?\\n\\s*3\\s*\\r?\\n\\s*([A-Za-z0-9_\\-]+)").find(head)
            ?: return Charsets.UTF_8
        return when (m.groupValues[1].uppercase()) {
            "UTF-8", "UTF8" -> Charsets.UTF_8
            "ANSI_936", "CP936", "GBK" -> Charset.forName("GBK")
            "ANSI_950", "CP950", "BIG5" -> Charset.forName("Big5")
            "ANSI_932", "CP932", "SJIS", "SHIFT_JIS" -> Charset.forName("SJIS")
            "ANSI_949", "CP949", "EUC-KR" -> Charset.forName("EUC-KR")
            "ANSI_1361", "JOHAB" -> Charset.forName("x-Johab")
            "ANSI_874", "TIS-620" -> Charset.forName("TIS-620")
            else -> if (m.groupValues[1].uppercase().startsWith("ANSI_125"))
                Charset.forName("windows-${m.groupValues[1].substring(5)}")
            else Charsets.UTF_8
        }
    }

    /** 整个字节流为严格合法 UTF-8 且至少含一个非 ASCII 字符时返回 true。 */
    private fun isStrictUtf8WithNonAscii(bytes: ByteArray): Boolean {
        var i = 0
        var nonAscii = false
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            if (b0 < 0x80) { i++; continue }
            nonAscii = true
            val len = when {
                b0 and 0xE0 == 0xC0 -> 2
                b0 and 0xF0 == 0xE0 -> 3
                b0 and 0xF8 == 0xF0 -> 4
                else -> return false
            }
            if (i + len > bytes.size) return false
            for (k in 1 until len) {
                if ((bytes[i + k].toInt() and 0xFF) and 0xC0 != 0x80) return false
            }
            i += len
        }
        return nonAscii
    }

    private companion object {
        const val TAG = "Moline/DWG"
    }
}

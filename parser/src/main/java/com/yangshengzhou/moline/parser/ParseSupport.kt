package com.yangshengzhou.moline.parser

import java.io.File

/** 文件格式嗅探：主进程与解析进程共用，避免两处判断漂移。 */
object ParseSupport {

    /** 返回格式标识（DXF / DWG / PLT / NC / PTS / PNG / JPG / BMP / WEBP / GIF / HEIF / AVIF / PDF / ZIP），无法识别返回 null；只读取头部少量字节。 */
    fun formatOf(file: File): String? {
        val name = file.name
        if (name.endsWith(".dwg", ignoreCase = true)) return "DWG"
        if (name.endsWith(".dxf", ignoreCase = true)) return "DXF"
        if (name.endsWith(".plt", ignoreCase = true) ||
            name.endsWith(".hpgl", ignoreCase = true) ||
            name.endsWith(".hpg", ignoreCase = true) ||
            name.endsWith(".prn", ignoreCase = true)
        ) return "PLT"
        if (name.endsWith(".nc", ignoreCase = true) ||
            name.endsWith(".cnc", ignoreCase = true) ||
            name.endsWith(".gcode", ignoreCase = true) ||
            name.endsWith(".tap", ignoreCase = true)
        ) return "NC"
        if (name.endsWith(".png", ignoreCase = true)) return "PNG"
        if (name.endsWith(".jpg", ignoreCase = true) ||
            name.endsWith(".jpeg", ignoreCase = true)
        ) return "JPG"
        if (name.endsWith(".bmp", ignoreCase = true)) return "BMP"
        if (name.endsWith(".webp", ignoreCase = true)) return "WEBP"
        if (name.endsWith(".gif", ignoreCase = true)) return "GIF"
        if (name.endsWith(".pdf", ignoreCase = true)) return "PDF"
        if (name.endsWith(".zip", ignoreCase = true) ||
            name.endsWith(".jar", ignoreCase = true) ||
            name.endsWith(".kmz", ignoreCase = true)
        ) return "ZIP"
        if (name.endsWith(".heic", ignoreCase = true) ||
            name.endsWith(".heif", ignoreCase = true)
        ) return "HEIF"
        if (name.endsWith(".avif", ignoreCase = true)) return "AVIF"
        if (name.endsWith(".csv", ignoreCase = true) ||
            name.endsWith(".xyz", ignoreCase = true) ||
            name.endsWith(".pts", ignoreCase = true)
        ) return "PTS"
        if (file.length() == 0L) return null

        val header = ByteArray(32)
        val n = file.inputStream().use { it.read(header) }
        val h = header
        // AutoCAD 版本戳：AC1009 / AC1015 / AC1018 / ...
        if (n >= 3 &&
            h[0] == 'A'.code.toByte() &&
            h[1] == 'C'.code.toByte() &&
            h[2] == '1'.code.toByte()
        ) return "DWG"
        // 二进制 DXF：头 22 字节为 "AutoCAD Binary DXF" + CR + LF + 0x1A + 0x00
        if (n >= 22 &&
            String(h, 0, 18, Charsets.US_ASCII) == "AutoCAD Binary DXF" &&
            h[18] == '\r'.code.toByte() &&
            h[19] == '\n'.code.toByte() &&
            h[20] == 0x1A.toByte() &&
            h[21] == 0x00.toByte()
        ) return "DXF"
        if (n >= 5 &&
            h[0] == '%'.code.toByte() && h[1] == 'P'.code.toByte() &&
            h[2] == 'D'.code.toByte() && h[3] == 'F'.code.toByte() &&
            h[4] == '-'.code.toByte()
        ) return "PDF"
        // PNG 签名：89 50 4E 47 0D 0A 1A 0A
        if (n >= 8 &&
            h[0] == 0x89.toByte() && h[1] == 'P'.code.toByte() &&
            h[2] == 'N'.code.toByte() && h[3] == 'G'.code.toByte()
        ) return "PNG"
        // JPEG：FF D8 FF
        if (n >= 3 && h[0] == 0xFF.toByte() && h[1] == 0xD8.toByte() && h[2] == 0xFF.toByte()) return "JPG"
        // GIF：GIF87a / GIF89a
        if (n >= 6) {
            val sig = String(h, 0, 6, Charsets.US_ASCII)
            if (sig == "GIF87a" || sig == "GIF89a") return "GIF"
        }
        // BMP：BM
        if (n >= 2 && h[0] == 'B'.code.toByte() && h[1] == 'M'.code.toByte()) return "BMP"
        // HEIF / AVIF：offset 4 为 "ftyp"，offset 8 为品牌
        if (n >= 12 && String(h, 4, 4, Charsets.US_ASCII) == "ftyp") {
            return when (String(h, 8, 4, Charsets.US_ASCII).lowercase()) {
                "heic", "heix", "mif1", "msf1" -> "HEIF"
                "avif", "avis" -> "AVIF"
                else -> null
            }
        }
        // WEBP：RIFF????WEBP
        if (n >= 12 &&
            h[0] == 'R'.code.toByte() && h[1] == 'I'.code.toByte() &&
            h[2] == 'F'.code.toByte() && h[3] == 'F'.code.toByte() &&
            h[8] == 'W'.code.toByte() && h[9] == 'E'.code.toByte() &&
            h[10] == 'B'.code.toByte() && h[11] == 'P'.code.toByte()
        ) return "WEBP"
        // ZIP：PK\x03\x04 / PK\x05\x06 / PK\x07\x08
        if (n >= 4 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte() &&
            (h[2] == 3.toByte() || h[2] == 5.toByte() || h[2] == 7.toByte())
        ) return "ZIP"
        // ASCII DXF 以 "0" 组起始（与旧版判定保持一致）
        return if (h[0] == '0'.code.toByte()) "DXF" else null
    }

    /** 栅格类格式（位图 / PDF）：走独立查看屏，不参与矢量测量。 */
    fun isRaster(format: String?): Boolean =
        format == "PDF" || format == "PNG" || format == "JPG" ||
            format == "BMP" || format == "WEBP" || format == "GIF" ||
            format == "HEIF" || format == "AVIF"

    /** 压缩包内可打开条目的扩展名白名单。 */
    private val SUPPORTED_EXT = setOf(
        "dxf", "dwg",
        "plt", "hpgl", "hpg", "prn",
        "nc", "cnc", "gcode", "tap",
        "csv", "xyz", "pts",
        "png", "jpg", "jpeg", "bmp", "webp", "gif", "heic", "heif", "avif",
        "pdf", "zip", "jar", "kmz",
    )

    /** 文件名是否为本工具可打开的图纸/文档格式（用于压缩包条目过滤）。 */
    fun isSupportedDocument(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXT
    }
}

package com.yangshengzhou.moline.dxf

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * 二进制 DXF → ASCII DXF 转码器。
 *
 * 二进制 DXF 以 22 字节哨兵 "AutoCAD Binary DXF\\r\\n\\x1A\\x00" 开头，
 * 其后为「2 字节小端组码 + 按类型二进制编码的值」的连续流，段结构与 ASCII DXF 相同。
 * 这里按官方组码类型表还原为 ASCII 文本，交给既有的 [DxfParser] 处理，
 * 避免为二进制格式单独维护一套实体解析逻辑。
 *
 * 任何未知组码或截断都安全停止，返回已成功还原的部分，绝不抛异常。
 */
object BinaryDxf {

    private val SENTINEL = "AutoCAD Binary DXF\r\n\u001A\u0000".toByteArray(StandardCharsets.US_ASCII)

    /** 严格 UTF-8 解码器：失败（抛异常）时回退到 ISO-8859-1 逐字节还原。 */
    private val UTF8_STRICT = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    /** 判断是否为二进制 DXF（读文件头 22 字节比对哨兵）。 */
    fun isBinary(bytes: ByteArray): Boolean {
        if (bytes.size < SENTINEL.size) return false
        for (i in SENTINEL.indices) if (bytes[i] != SENTINEL[i]) return false
        return true
    }

    /** 转码为 ASCII DXF 文本；输入不是二进制 DXF 时返回 null。 */
    fun toAsciiText(bytes: ByteArray): String? {
        if (!isBinary(bytes)) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(SENTINEL.size)
        val out = StringBuilder(bytes.size / 2 + 64)
        while (buf.remaining() >= 2) {
            val code = buf.short.toInt() and 0xFFFF
            val start = out.length
            out.append("  ").append(code).append('\n')
            val ok = readValue(buf, code, out)
            if (!ok) {
                // 未知组码/数据截断：丢弃这一条，保留此前还原内容
                out.setLength(start)
                break
            }
            out.append('\n')
        }
        return out.toString()
    }

    /** 按组码类型读取一个值并写入文本；无法识别或数据不足返回 false。 */
    private fun readValue(buf: ByteBuffer, code: Int, out: StringBuilder): Boolean {
        when (code) {
            in 0..9 -> return readString(buf, out)
            in 10..39 -> return readDouble(buf, out)
            in 40..59 -> return readDouble(buf, out)
            in 60..79 -> return readInt16(buf, out)
            in 90..99 -> return readInt32(buf, out)
            100 -> return readString(buf, out)
            in 101..102 -> return readString(buf, out)
            105 -> return readString(buf, out)
            in 110..149 -> return readDouble(buf, out)
            in 160..169 -> return readInt64(buf, out)
            in 170..179 -> return readInt16(buf, out)
            in 210..239 -> return readDouble(buf, out)
            in 270..289 -> return readInt16(buf, out)
            in 290..299 -> return readBool(buf, out)
            in 300..309 -> return readString(buf, out)
            in 310..319 -> return readChunk(buf, out)
            in 320..369 -> return readString(buf, out)
            in 370..389 -> return readInt16(buf, out)
            in 390..399 -> return readString(buf, out)
            in 400..409 -> return readInt16(buf, out)
            in 410..419 -> return readString(buf, out)
            in 420..429 -> return readInt32(buf, out)
            in 430..439 -> return readString(buf, out)
            in 440..449 -> return readInt32(buf, out)
            in 450..459 -> return readInt32(buf, out)
            in 460..469 -> return readDouble(buf, out)
            in 470..479 -> return readString(buf, out)
            999 -> return readString(buf, out)
            in 1000..1009 -> return readString(buf, out)
            in 1010..1059 -> return readDouble(buf, out)
            in 1060..1070 -> return readInt16(buf, out)
            1071 -> return readInt32(buf, out)
            else -> return false
        }
    }

    /** 读取 NUL 结尾字符串，按 UTF-8 严格解码、失败回退 ISO-8859-1。 */
    private fun readString(buf: ByteBuffer, out: StringBuilder): Boolean {
        val start = buf.position()
        var i = start
        val limit = buf.limit()
        while (i < limit && buf.get(i) != 0.toByte()) i++
        if (i >= limit) return false // 未找到终止符，视为截断
        val len = i - start
        val arr = ByteArray(len)
        buf.position(start)
        buf.get(arr)
        buf.position(i + 1) // 跳过 NUL
        out.append(decode(arr))
        return true
    }

    private fun readChunk(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 4) return false
        val len = buf.int
        if (len < 0 || buf.remaining() < len) return false
        val arr = ByteArray(len)
        buf.get(arr)
        // 二进制块以十六进制文本保留，避免破坏 ASCII 行结构
        for (b in arr) out.append("%02x".format(b))
        return true
    }

    private fun readDouble(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 8) return false
        out.append(buf.double.toString())
        return true
    }

    private fun readInt64(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 8) return false
        out.append(buf.long.toString())
        return true
    }

    private fun readInt32(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 4) return false
        out.append(buf.int.toString())
        return true
    }

    private fun readInt16(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 2) return false
        out.append(buf.short.toString())
        return true
    }

    private fun readBool(buf: ByteBuffer, out: StringBuilder): Boolean {
        if (buf.remaining() < 1) return false
        out.append(if (buf.get().toInt() == 0) "0" else "1")
        return true
    }

    private fun decode(arr: ByteArray): String = runCatching {
        UTF8_STRICT.decode(ByteBuffer.wrap(arr)).toString()
    }.getOrNull() ?: String(arr, StandardCharsets.ISO_8859_1)
}

package com.yangshengzhou.moline.parser

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.yangshengzhou.moline.core.BlockExpander
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.LcgFormat
import com.yangshengzhou.moline.dxf.BinaryDxf
import com.yangshengzhou.moline.dxf.DxfParser
import com.yangshengzhou.moline.dxf.GcodeParser
import com.yangshengzhou.moline.dxf.HpglParser
import com.yangshengzhou.moline.dxf.PointsParser
import java.io.File
import java.security.MessageDigest

/**
 * 解析进程（`:parser`）。接收主进程 Messenger 请求，在独立进程内解析 DXF / PLT / NC / PTS，
 * 结果写 lcg v2 临时文件并回传路径（ADR-005）。DWG 由 ODA 内核在看图页直接加载，不进本进程。
 *
 * 消息在主线程外的工作线程处理，避免阻塞本进程主线程。
 */
class ParserService : Service() {

    private val workerThread = HandlerThread("MolineParser")
    private lateinit var incoming: Messenger

    override fun onCreate() {
        super.onCreate()
        workerThread.start()
        val worker = object : Handler(workerThread.looper) {
            override fun handleMessage(msg: Message) = handle(msg)
        }
        incoming = Messenger(worker)
        // 清缓存含文件 IO，放工作线程，避免阻塞本进程主线程
        Handler(workerThread.looper).post { cleanupStale() }
    }

    override fun onBind(intent: Intent): IBinder = incoming.binder

    override fun onDestroy() {
        workerThread.quitSafely()
        super.onDestroy()
    }

    private fun handle(msg: Message) {
        val source = msg.data.getString(ParseContracts.EXTRA_SOURCE)
        if (source == null) {
            reply(msg, false, null, "missing source", "", 0L)
            return
        }
        try {
            val start = System.nanoTime()
            val src = File(source)
            val format = ParseSupport.formatOf(src)
            if (format == null) {
                reply(msg, false, null, "unsupported format", "", 0L)
                return
            }
            // 解析缓存：同一快照（路径 + 大小 + 修改时间 + lcg 版本）直接复用，
            // 重复打开最近图纸不必再等数十秒 native 解析
            val cache = cacheFile(src)
            if (cache != null && cache.exists() && cache.length() > 0L) {
                Log.i(TAG, "cache hit ${cache.name}")
                reply(msg, true, cache.absolutePath, null, format, 0L, keep = true)
                return
            }
            val model = parse(src, format)
            if (model == null) {
                reply(msg, false, null, "parse failed", "", 0L)
                return
            }
            Log.i(TAG, "parsed ${model.entityCount} entities, ${model.blocks.size} blocks, ${model.inserts.size} inserts")
            val elapsedMs = (System.nanoTime() - start) / 1_000_000L
            // 新解析落在 lcg 缓存路径上，回传 keep，否则主进程读后误删会导致缓存永不命中
            val cached = cache != null
            val out = cache ?: File(cacheDir, "parse_${System.currentTimeMillis()}.lcg")
            // 先写临时文件再改名，避免主进程读到写了一半的结果
            val tmp = File(out.parentFile, out.name + ".tmp")
            try {
                LcgFormat.write(tmp, model)
                if (!tmp.renameTo(out)) {
                    tmp.delete()
                    out.delete()
                    LcgFormat.write(out, model)
                }
            } catch (t: Throwable) {
                // 写盘失败不留半截文件，否则坏缓存会被后续命中
                tmp.delete()
                out.delete()
                throw t
            }
            Log.i(TAG, "wrote ${out.length()} bytes, ${model.entityCount} entities")
            reply(msg, true, out.absolutePath, null, format, elapsedMs, keep = cached)
        } catch (t: Throwable) {
            Log.e(TAG, "parse crashed", t)
            // 崩溃路径下 Bundle/Message 分配也可能失败（如 OOM），不允许二次抛出
            runCatching { reply(msg, false, null, t.message ?: "crash", "", 0L) }
        }
    }

    private fun parse(src: File, format: String): DrawingModel? {
        if (!src.exists()) return null
        val model = when (format) {
            "DXF" -> {
                // 二进制 DXF 先转码为 ASCII 文本，复用同一套实体解析
                val head = ByteArray(22)
                // read() 可能短读，必须读满魔数长度，否则二进制 DXF 会被误当 ASCII 解析
                var n = 0
                src.inputStream().use { input ->
                    while (n < head.size) {
                        val read = input.read(head, n, head.size - n)
                        if (read < 0) break
                        n += read
                    }
                }
                if (n == head.size && BinaryDxf.isBinary(head)) {
                    val text = BinaryDxf.toAsciiText(readAll(src, format))
                    if (text.isNullOrEmpty()) null else DxfParser(text).parse()
                } else {
                    // 流式读取，避免整份 DXF 进内存；按 $DWGCODEPAGE 解码，兼容 GBK 中文 DXF
                    DxfParser(src, DxfParser.detectCharset(src)).parse()
                }
            }
            "PLT" -> HpglParser.parse(readAll(src, format))
            "NC" -> GcodeParser.parse(readAll(src, format))
            "PTS" -> PointsParser.parse(readAll(src, format))
            else -> null
        } ?: return null
        return BlockExpander.expand(model)
    }

    /** 整份读入内存前先卡体积：超限给出明确原因，而不是让 OOM 变成模糊的"解析失败"。 */
    private fun readAll(src: File, format: String): ByteArray {
        val size = src.length()
        require(size <= ParseContracts.MAX_IN_MEMORY_BYTES) {
            "文件过大（${size / 1024 / 1024} MB），$format 上限 ${ParseContracts.MAX_IN_MEMORY_BYTES / 1024 / 1024} MB"
        }
        return src.readBytes()
    }

    private fun reply(
        msg: Message,
        ok: Boolean,
        path: String?,
        error: String?,
        format: String,
        durationMs: Long,
        keep: Boolean = false,
    ) {
        val replyTo = msg.replyTo ?: return
        val data = Bundle().apply {
            putBoolean(ParseContracts.EXTRA_OK, ok)
            putString(ParseContracts.EXTRA_PATH, path)
            putString(ParseContracts.EXTRA_ERROR, error)
            putString(ParseContracts.EXTRA_FORMAT, format)
            putLong(ParseContracts.EXTRA_DURATION_MS, durationMs)
            putBoolean(ParseContracts.EXTRA_KEEP, keep)
        }
        try {
            replyTo.send(Message.obtain(null, ParseContracts.MSG_RESULT).apply { this.data = data })
        } catch (e: RemoteException) {
            Log.w(TAG, "reply failed", e)
        }
    }

    /**
     * 缓存文件：源文件绝对路径 + 大小 + 修改时间 + lcg 版本做 MD5。
     * 任一变化即视为不同图纸，自然失效；快照复用（[FileSupport]）时路径稳定，命中率有保障。
     */
    private fun cacheFile(src: File): File? {
        if (!src.exists()) return null
        val key = "${src.absolutePath}|${src.length()}|${src.lastModified()}|${LcgFormat.VERSION}"
        val hex = MessageDigest.getInstance("MD5").digest(key.toByteArray())
            .joinToString("") { String.format("%02x", it.toInt() and 0xff) }
        val dir = File(cacheDir, "lcg")
        // 缓存目录可能被系统或用户清除应用缓存删除，FileOutputStream 不会自动建目录
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "c_$hex.lcg")
    }

    private fun cleanupStale() {
        val now = System.currentTimeMillis()
        cacheDir.listFiles()?.forEach { f ->
            val stale = f.name.startsWith("parse_") && f.name.endsWith(".lcg") &&
                now - f.lastModified() > 60 * 60 * 1000L
            if (stale) f.delete()
        }
        // lcg 缓存：7 天未命中或超出数量上限（保留最近修改的若干份）时清理
        val dir = File(cacheDir, "lcg")
        val files = dir.listFiles()?.filter { it.name.endsWith(".lcg") }.orEmpty()
        files.forEach { f ->
            if (now - f.lastModified() > CACHE_TTL_MS) f.delete()
        }
        val rest = files.filter { it.exists() }.sortedBy { it.lastModified() }
        if (rest.size > MAX_CACHE_FILES) {
            rest.dropLast(MAX_CACHE_FILES).forEach { it.delete() }
        }
    }

    private companion object {
        const val TAG = "Moline/Parser"
        const val MAX_CACHE_FILES = 12
        const val CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000L
    }
}

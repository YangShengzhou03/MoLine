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
import com.yangshengzhou.moline.dwg.DwgParser
import com.yangshengzhou.moline.dxf.BinaryDxf
import com.yangshengzhou.moline.dxf.DxfParser
import com.yangshengzhou.moline.dxf.GcodeParser
import com.yangshengzhou.moline.dxf.HpglParser
import com.yangshengzhou.moline.dxf.PointsParser
import java.io.File

/**
 * 解析进程（`:parser`）。接收主进程 Messenger 请求，在独立进程内解析 DWG/DXF，
 * 结果写 lcg v2 临时文件并回传路径（ADR-005）。native 崩溃只影响本进程。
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
        cleanupStale()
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
            val model = parse(src, format)
            if (model == null) {
                reply(msg, false, null, "parse failed", "", 0L)
                return
            }
            val elapsedMs = (System.nanoTime() - start) / 1_000_000L
            val out = File(cacheDir, "parse_${System.currentTimeMillis()}.lcg")
            LcgFormat.write(out, model)
            Log.i(TAG, "wrote ${out.length()} bytes, ${model.entityCount} entities")
            reply(msg, true, out.absolutePath, null, format, elapsedMs)
        } catch (t: Throwable) {
            Log.e(TAG, "parse crashed", t)
            reply(msg, false, null, t.message ?: "crash", "", 0L)
        }
    }

    private fun parse(src: File, format: String): DrawingModel? {
        if (!src.exists()) return null
        val model = when (format) {
            "DXF" -> {
                // 二进制 DXF 先转码为 ASCII 文本，复用同一套实体解析
                val bytes = src.readBytes()
                if (BinaryDxf.isBinary(bytes)) {
                    val text = BinaryDxf.toAsciiText(bytes)
                    if (text.isNullOrEmpty()) null else DxfParser(text).parse()
                } else {
                    DxfParser(src.readText()).parse()
                }
            }
            "DWG" -> DwgParser(cacheDir).parse(src.absolutePath)
            "PLT" -> HpglParser.parse(src.readBytes())
            "NC" -> GcodeParser.parse(src.readBytes())
            "PTS" -> PointsParser.parse(src.readBytes())
            else -> null
        } ?: return null
        return BlockExpander.expand(model)
    }

    private fun reply(
        msg: Message,
        ok: Boolean,
        path: String?,
        error: String?,
        format: String,
        durationMs: Long,
    ) {
        val replyTo = msg.replyTo ?: return
        val data = Bundle().apply {
            putBoolean(ParseContracts.EXTRA_OK, ok)
            putString(ParseContracts.EXTRA_PATH, path)
            putString(ParseContracts.EXTRA_ERROR, error)
            putString(ParseContracts.EXTRA_FORMAT, format)
            putLong(ParseContracts.EXTRA_DURATION_MS, durationMs)
        }
        try {
            replyTo.send(Message.obtain(null, ParseContracts.MSG_RESULT).apply { this.data = data })
        } catch (e: RemoteException) {
            Log.w(TAG, "reply failed", e)
        }
    }

    private fun cleanupStale() {
        val now = System.currentTimeMillis()
        cacheDir.listFiles()?.forEach { f ->
            val stale = f.name.startsWith("parse_") && f.name.endsWith(".lcg") &&
                now - f.lastModified() > 60 * 60 * 1000L
            if (stale) f.delete()
        }
    }

    private companion object {
        const val TAG = "Moline/Parser"
    }
}

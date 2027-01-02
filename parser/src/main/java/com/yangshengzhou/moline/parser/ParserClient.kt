package com.yangshengzhou.moline.parser

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.LcgFormat
import com.yangshengzhou.moline.core.ParseStats
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** 解析结果：模型为空时 [error] 携带可读诊断信息（失败环节 + 原始错误）。 */
class ParseResult(val model: DrawingModel?, val error: String?)

/**
 * 主进程侧解析客户端：绑定 `:parser` 服务，发送源文件路径，等待 lcg 回传后读出模型。
 * 超时或断连返回失败结果，调用方按"无法打开"降级（ADR-005）。
 *
 * 阻塞式 API，调用方须在工作线程执行。
 */
class ParserClient(private val context: Context) {

    fun parse(sourcePath: String, timeoutMs: Long = ParseContracts.TIMEOUT_MS): DrawingModel? =
        parseDetailed(sourcePath, timeoutMs).model

    /** 带诊断的解析：失败时返回错误说明（用于打开失败诊断展示）。 */
    fun parseDetailed(sourcePath: String, timeoutMs: Long = ParseContracts.TIMEOUT_MS): ParseResult {
        // 阻塞等待回传：主线程调用会死锁到超时，这里直接拒绝而不是静默卡死
        check(Looper.myLooper() != Looper.getMainLooper()) { "parseDetailed 必须在工作线程调用" }
        return try {
            doParse(sourcePath, timeoutMs)
        } catch (e: CancellationException) {
            // 取消必须继续向上抛，否则结构化并发失效
            throw e
        } catch (e: InterruptedException) {
            // 等待被中断＝协程已取消：恢复中断位并按取消上抛，不能报成"解析失败"
            Thread.currentThread().interrupt()
            throw CancellationException("parse cancelled: ${e.message}")
        } catch (e: Throwable) {
            Log.w(TAG, "parse error", e)
            ParseResult(null, "parse error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun doParse(sourcePath: String, timeoutMs: Long): ParseResult {
        val latch = CountDownLatch(1)
        val result = arrayOfNulls<File>(1)
        var keep = false
        var format = ""
        var durationMs = 0L
        var remoteError: String? = null

        val reply = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what != ParseContracts.MSG_RESULT) return
                val d = msg.data ?: run {
                    latch.countDown()
                    return
                }
                format = d.getString(ParseContracts.EXTRA_FORMAT) ?: ""
                durationMs = d.getLong(ParseContracts.EXTRA_DURATION_MS, 0L)
                if (d.getBoolean(ParseContracts.EXTRA_OK)) {
                    result[0] = d.getString(ParseContracts.EXTRA_PATH)?.let { File(it) }
                    keep = d.getBoolean(ParseContracts.EXTRA_KEEP, false)
                } else {
                    remoteError = d.getString(ParseContracts.EXTRA_ERROR)
                    Log.w(TAG, "parse failed: $remoteError")
                }
                latch.countDown()
            }
        })

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val remote = Messenger(service)
                val m = Message.obtain().apply {
                    what = ParseContracts.MSG_PARSE
                    replyTo = reply
                    data = Bundle().apply { putString(ParseContracts.EXTRA_SOURCE, sourcePath) }
                }
                try {
                    remote.send(m)
                } catch (e: RemoteException) {
                    Log.w(TAG, "send failed", e)
                    remoteError = "send failed: ${e.message}"
                    latch.countDown()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                // 服务进程被杀：不写原因的话上层只能看到笼统的 "parse failed"
                remoteError = "parser service disconnected"
                latch.countDown()
            }
        }

        val bound = context.bindService(
            Intent(context, ParserService::class.java),
            connection,
            Context.BIND_AUTO_CREATE,
        )
        if (!bound) return ParseResult(null, "parser service unavailable")

        // 协程取消会让 await 抛 InterruptedException，finally 保证解绑，避免服务连接泄漏
        val completed = try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            runCatching { context.unbindService(connection) }
        }
        if (!completed) {
            Log.w(TAG, "parse timeout after ${timeoutMs}ms")
            return ParseResult(null, "timeout after ${timeoutMs}ms")
        }

        val file = result[0] ?: return ParseResult(null, remoteError ?: "parse failed")
        val parsed = try {
            LcgFormat.read(file)
        } catch (e: Throwable) {
            Log.w(TAG, "lcg read failed", e)
            null
        } finally {
            // 缓存文件要留给下次复用，只有本次新解析的临时结果才删除
            if (!keep) file.delete()
        } ?: run {
            // 坏缓存（截断/损坏）必须删除，否则会永久命中导致该图纸再也打不开
            runCatching { file.delete() }
            return ParseResult(null, "result conversion failed")
        }
        // lcg 只承载模型；格式与耗时走消息 Bundle 回传（见 ParseContracts）
        return ParseResult(
            DrawingModel(
                geometry = parsed.geometry,
                layers = parsed.layers,
                blocks = parsed.blocks,
                inserts = parsed.inserts,
                bounds = parsed.bounds,
                extBounds = parsed.extBounds,
                skippedCount = parsed.skippedCount,
                stats = ParseStats(format, durationMs, parsed.skippedCount),
                linetypes = parsed.linetypes,
                layouts = parsed.layouts,
            ),
            null,
        )
    }

    private companion object {
        const val TAG = "Moline/Parser"
    }
}

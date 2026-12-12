package com.yangshengzhou.moline.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.yangshengzhou.moline.engine.ThumbnailRenderer
import com.yangshengzhou.moline.parser.ParserClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 图纸缩略图加载器：内存 LRU + 磁盘 PNG 两级缓存。
 * 生成路径复用打开图纸的同一链路（复制 Uri → [ParserClient] 解析 → [ThumbnailRenderer] 渲染），
 * 结果落盘，后续列表滚动直接命中缓存。
 */
object Thumbnails {
    private const val DIR = "thumbs"
    private const val MAX_MEM_BYTES = 8 * 1024 * 1024

    // 按字节计量，避免固定条目数在大屏/多图纸下内存失控
    private val mem = object : LruCache<String, Bitmap>(MAX_MEM_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val generateLock = Mutex()

    fun getCached(uri: String): Bitmap? = mem.get(key(uri))

    suspend fun load(context: Context, client: ParserClient, uri: String): Bitmap? {
        val k = key(uri)
        mem.get(k)?.let { return it }
        return withContext(Dispatchers.IO) {
            val result = fromDisk(context, k) ?: generate(context, client, uri, k)
            if (result != null) mem.put(k, result)
            result
        }
    }

    private fun fromDisk(context: Context, k: String): Bitmap? {
        val f = File(File(context.cacheDir, DIR), "$k.png")
        if (!f.exists()) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    private suspend fun generate(context: Context, client: ParserClient, uri: String, k: String): Bitmap? =
        generateLock.withLock {
            val dir = File(context.cacheDir, DIR).apply { mkdirs() }
            val disk = File(dir, "$k.png")
            if (disk.exists()) {
                runCatching { BitmapFactory.decodeFile(disk.absolutePath) }.getOrNull()?.let { return@withLock it }
            }
            val parsed = Uri.parse(uri)
            // 复用持久快照（存在且新鲜时不重复复制）；快照是复用资源，生成缩略图后不删除
            val source = if (FileSupport.hasFreshSnapshot(context, parsed)) {
                FileSupport.snapshotFile(context, parsed)
            } else {
                FileSupport.copyUriToFile(context, parsed) ?: return@withLock null
            }
            val model = runCatching { client.parse(source.absolutePath) }.getOrNull() ?: return@withLock null
            val bmp = ThumbnailRenderer.render(model) ?: return@withLock null
            runCatching {
                disk.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
            bmp
        }

    private fun key(uri: String): String = uri.hashCode().toString()

    /** 清空内存与磁盘缩略图缓存（设置页「清除缩略图缓存」入口）。 */
    fun clear(context: Context) {
        mem.evictAll()
        runCatching { File(context.cacheDir, DIR).deleteRecursively() }
    }

    /** 磁盘缩略图缓存占用字节数（设置页数据子页展示用）。 */
    fun diskUsage(context: Context): Long = runCatching {
        File(context.cacheDir, DIR).walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)
}

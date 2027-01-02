package com.yangshengzhou.moline.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest

/**
 * SAF Uri 读取工具：把只读 Uri 落到应用私有目录的持久快照，
 * 供解析器按路径访问，并支撑「最近打开」在 SAF 授权过期后仍可离线重开（ADR-040）。
 */
object FileSupport {

    private const val TAG = "FileSupport"

    /** DocumentsContract 的最后修改时间列名。 */
    private const val LAST_MODIFIED = "last_modified"

    /** 同一快照可能被打开链路、缩略图生成与批量导出并发触发，串行复制避免交错写坏 */
    private val copyLock = Any()

    /** 快照目录：uri 哈希前缀避免同名覆盖；文件保留以支持再次打开。 */
    private fun snapshotsDir(context: Context): File =
        File(context.filesDir, "snapshots").apply { mkdirs() }

    /** SAF 提供的文件名（含扩展名）；不可得时回退到 Uri 末段。 */
    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else {
                null
            }
        }
    }.getOrNull()

    fun snapshotFile(context: Context, uri: Uri): File {
        // 必须保留扩展名：MediaStore 等 Uri 的 lastPathSegment 是数字 ID，
        // 仅用它会让格式嗅探退化为魔数判断（如 CSV 无签名则无法识别）。
        val base = displayName(context, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "import.tmp"
        val safe = base.replace(Regex("[/\\\\:*?\"<>|]"), "_")
        return File(snapshotsDir(context), "${stableKey(uri.toString())}_$safe")
    }

    /** Uri 的稳定指纹：32 位 hashCode 会碰撞，碰撞时两张不同图纸会共用同一份快照/缩略图。 */
    fun stableKey(uri: String): String =
        BigInteger(1, MessageDigest.getInstance("MD5").digest(uri.toByteArray())).toString(16)

    /** SAF 提供的文件大小；不可得返回 -1。 */
    private fun querySize(context: Context, uri: Uri): Long =
        queryLong(context, uri, OpenableColumns.SIZE)

    private fun queryLong(context: Context, uri: Uri, column: String): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(column)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getLong(idx) else -1L
        } ?: -1L
    }.getOrDefault(-1L)

    /** 快照存在且与源文件一致时可直接复用，跳过复制。 */
    fun hasFreshSnapshot(context: Context, uri: Uri): Boolean {
        val snap = snapshotFile(context, uri)
        if (!snap.exists() || snap.length() == 0L) return false
        val size = querySize(context, uri)
        if (size >= 0L && size != snap.length()) return false
        // 大小相同但内容可能已变，用源文件修改时间兜底
        val modified = queryLong(context, uri, LAST_MODIFIED)
        return modified <= 0L || snap.lastModified() >= modified
    }

    /**
     * 把 Uri 内容复制为持久快照并返回；[onProgress] 上报 (已复制字节, 总字节)，
     * 总大小未知时为 -1。复制失败返回 null（授权过期、文件被删等）。
     */
    fun copyUriToFile(
        context: Context,
        uri: Uri,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): File? {
        val file = snapshotFile(context, uri)
        val total = querySize(context, uri)
        val result: File? = synchronized(copyLock) {
            val input = try {
                context.contentResolver.openInputStream(uri)
            } catch (t: Throwable) {
                Log.w(TAG, "openInputStream failed: $uri", t)
                null
            } ?: return null
            try {
                input.use { src ->
                    file.outputStream().use { output ->
                        val buf = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        var copied = 0L
                        var lastPct = -1
                        while (true) {
                            val n = src.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            copied += n
                            if (total > 0) {
                                val pct = (copied * 100 / total).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(copied, total)
                                }
                            }
                        }
                    }
                }
                file
            } catch (it: Throwable) {
                // 复制中断删除半截快照，避免下次误判为新鲜缓存
                file.delete()
                Log.w(TAG, "copyUriToFile failed: $uri", it)
                null
            }
        }
        return result
    }

    /** 删除该 Uri 对应的持久快照（移除记录 / 清除历史时调用）。 */
    fun deleteSnapshot(context: Context, uri: Uri) {
        runCatching { snapshotFile(context, uri).delete() }
    }
}

package com.yangshengzhou.moline.ui.screen.viewer

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.parser.ParseSupport
import com.yangshengzhou.moline.ui.component.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.component.LeafTopBar
import com.yangshengzhou.moline.ui.component.formatBytes
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

import java.util.zip.ZipFile

/** 压缩包内可打开条目：[path] 为 ZIP 内原始路径（唯一），[name] 仅用于展示。 */
private data class ArchiveEntry(val name: String, val path: String, val size: Long)

/**
 * 压缩包浏览屏：仅支持 ZIP（系统 java.util.zip）。
 * 列出内部可打开的图纸/图片/PDF，点击解压到私有缓存后交给上层打开。
 */
@Composable
fun ArchiveScreen(
    file: File,
    onOpenEntry: (File, String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(file) { mutableStateOf(true) }
    var entries by remember(file) { mutableStateOf<List<ArchiveEntry>>(emptyList()) }

    LaunchedEffect(file) {
        withContext(Dispatchers.IO) { runCatching { pruneArchives(context) } }
        val result = withContext(Dispatchers.IO) { runCatching { readEntries(file) } }
        loading = false
        entries = result.getOrElse { emptyList() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // 顶栏与其他页统一（flat 灰底融合），返回钮带无障碍描述
        LeafTopBar(
            title = file.name,
            flat = true,
            navigation = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            },
        )

        when {
            loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            entries.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.archive_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = LeafSpacing.ScreenH,
                    vertical = 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(entries, key = { it.path }) { entry ->
                    ArchiveRow(
                        entry = entry,
                        onClick = {
                            scope.launch {
                                val extracted = withContext(Dispatchers.IO) {
                                    runCatching { extractEntry(context, file, entry.path) }.getOrNull()
                                }
                                if (extracted != null) {
                                    onOpenEntry(extracted, entry.name)
                                } else {
                                    Toast.makeText(
                                        context,
                                        R.string.archive_extract_failed,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveRow(entry: ArchiveEntry, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeafTintedIconCircle(
            icon = iconFor(entry.name),
            circleSize = 38,
            iconSize = 20,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatBytes(entry.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun iconFor(name: String): ImageVector {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "pdf" -> Icons.Rounded.PictureAsPdf
        "png", "jpg", "jpeg", "bmp", "webp", "gif" -> Icons.Rounded.Image
        else -> Icons.Rounded.Description
    }
}

private const val MAX_ENTRIES = 500
private const val MAX_ENTRY_SIZE = 100L * 1024 * 1024
private const val ARCHIVE_TTL_MS = 24L * 60 * 60 * 1000

/** 读取压缩包内可打开条目；过大或过多时安全截断。 */
private fun readEntries(file: File): List<ArchiveEntry> {
    val result = mutableListOf<ArchiveEntry>()
    ZipFile(file).use { zip ->
        val all = zip.entries().toList()
        for (e in all) {
            if (e.isDirectory) continue
            val name = e.name.substringAfterLast('/')
            if (name.isEmpty() || !ParseSupport.isSupportedDocument(name)) continue
            if (e.size > MAX_ENTRY_SIZE) continue
            // e.size 可能为 -1（未知），统一按 0 展示；解压阶段另有流式上限
            result += ArchiveEntry(name, e.name, if (e.size > 0) e.size else 0L)
            if (result.size >= MAX_ENTRIES) break
        }
    }
    result.sortBy { it.name.lowercase() }
    return result
}

/** 解压单个条目到私有缓存目录，返回可打开的临时文件。 */
private fun extractEntry(context: android.content.Context, file: File, entryName: String): File {
    val dir = File(context.cacheDir, "archives").apply { mkdirs() }
    // 保留原条目名供记录展示；nanoTime 前缀避免不同压缩包同名条目相互覆盖
    val safe = entryName.replace(Regex("[/\\\\:*?\"<>|]"), "_")
    val out = File(dir, "${System.nanoTime()}_$safe")
    return try {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(entryName) ?: error("entry missing")
            if (entry.size > MAX_ENTRY_SIZE) error("entry too large")
            // 流式限流：entry.size 可能为 -1（未知），按实际读取量兜底，防超大条目写满磁盘
            zip.getInputStream(entry).use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_ENTRY_SIZE) error("entry too large")
                        output.write(buf, 0, n)
                    }
                }
            }
        }
        out
    } catch (t: Throwable) {
        // 解压中断删除半截文件，避免残留占用缓存
        out.delete()
        throw t
    }
}

/** 清理超过 24 小时未访问的解压临时文件，避免缓存无限增长。 */
private fun pruneArchives(context: android.content.Context) {
    val dir = File(context.cacheDir, "archives")
    val now = System.currentTimeMillis()
    dir.listFiles()?.forEach { f -> if (now - f.lastModified() > ARCHIVE_TTL_MS) f.delete() }
}




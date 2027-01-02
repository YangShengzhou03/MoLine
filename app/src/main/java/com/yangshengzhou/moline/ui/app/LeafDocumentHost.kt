package com.yangshengzhou.moline.ui.app

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.data.DrawingRepository
import com.yangshengzhou.moline.data.FileSupport
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.parser.ParseSupport
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.navigation.LeafNavigator
import com.yangshengzhou.moline.ui.navigation.LeafPage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「打开一张图纸」这条链路的状态机：复制快照 → 判格式（矢量 / 栅格 / 压缩包）→ 解析 → 落库。
 *
 * 从外壳里抽出来的原因：原先这段逻辑（含取消、栅格/压缩包分流）和页面切换、
 * 设置镜像一起挤在 MainActivity 里，一千行上下，改一处要通读全文。现在它只认自己的状态，
 * 外壳只负责把当前页面画出来。
 */
@Stable
class LeafDocumentHost(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repo: DrawingRepository,
    private val parser: ParserClient,
    private val settings: LeafSettingsState,
    private val nav: LeafNavigator,
    private val onRecords: (List<DrawingRecord>) -> Unit,
) {

    /** 当前矢量模型；null 表示还在加载或已失败。 */
    var model by mutableStateOf<DrawingModel?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var openFailed by mutableStateOf(false)
        private set

    /** 当前图纸的持久化引用（收藏/记录都以它为准）。 */
    var uri by mutableStateOf<Uri?>(null)
        private set

    var name by mutableStateOf("")
        private set

    /** 栅格（位图 / PDF）查看目标；非空时停在 RASTER 页。 */
    var rasterFile by mutableStateOf<File?>(null)
        private set

    var rasterKind by mutableStateOf("PNG")
        private set

    /** 压缩包浏览目标；非空时停在 ARCHIVE 页。 */
    var archiveFile by mutableStateOf<File?>(null)
        private set

    /** DWG 查看目标（ODA 内核直接加载，不产出 DrawingModel）；非空时停在 ODA 页。 */
    var odaFile by mutableStateOf<File?>(null)
        private set

    private var job: Job? = null

    /** 打开一个外部 Uri（SAF 或文件管理器）。 */
    fun open(target: Uri, displayName: String? = null) {
        // 文件名先按 Uri 末段占位，SAF 的真实文件名要跨进程查询，放到 IO 线程再补正
        val fallback = cleanName(target.lastPathSegment ?: target.toString())
        uri = target
        name = displayName?.let(::cleanName) ?: fallback
        loading = true
        openFailed = false
        model = null
        rasterFile = null
        archiveFile = null
        odaFile = null
        job?.cancel()
        nav.go(LeafPage.VIEWER)
        job = scope.launch(Dispatchers.IO) {
            runCatching {
                val resolved = name.takeIf { displayName != null }
                    ?: queryDisplayName(target)?.let(::cleanName)
                    ?: fallback
                if (resolved != name) withContext(Dispatchers.Main) { name = resolved }
                load(target, resolved)
            }.onFailure { error ->
                Log.e(TAG, "open drawing failed: $name", error)
                withContext(Dispatchers.Main) {
                    loading = false
                    openFailed = true
                }
            }
        }
    }

    private suspend fun load(target: Uri, displayName: String) {
        val snapshot = if (FileSupport.hasFreshSnapshot(context, target)) {
            FileSupport.snapshotFile(context, target)
        } else {
            FileSupport.copyUriToFile(context, target)
        }
        val format = snapshot?.let(ParseSupport::formatOf)

        // 栅格类（位图 / PDF）：不进矢量解析，直接进独立查看屏
        if (snapshot != null && format != null && ParseSupport.isRaster(format)) {
            repo.touch(target.toString(), displayName)
            val updated = repo.all()
            withContext(Dispatchers.Main) {
                loading = false
                rasterKind = format
                rasterFile = snapshot
                archiveFile = null
                onRecords(updated)
                nav.replaceTop(LeafPage.RASTER)
            }
            return
        }
        // 压缩包：列内部条目，选中后再按普通文件走一遍 open()
        if (snapshot != null && format == "ZIP") {
            repo.touch(target.toString(), displayName)
            val updated = repo.all()
            withContext(Dispatchers.Main) {
                loading = false
                archiveFile = snapshot
                rasterFile = null
                odaFile = null
                onRecords(updated)
                nav.replaceTop(LeafPage.ARCHIVE)
            }
            return
        }
        // DWG：交 ODA 内核打开出图（本进程只负责文件，不再解析成 DrawingModel）
        if (snapshot != null && format == "DWG") {
            repo.touch(target.toString(), displayName)
            val updated = repo.all()
            withContext(Dispatchers.Main) {
                loading = false
                rasterFile = null
                archiveFile = null
                odaFile = snapshot
                onRecords(updated)
                nav.replaceTop(LeafPage.ODA)
            }
            return
        }

        val parsed = snapshot?.let { parser.parseDetailed(it.absolutePath).model }
        val updated = if (parsed != null) {
            repo.touch(target.toString(), displayName)
            repo.all()
        } else {
            null
        }
        withContext(Dispatchers.Main) {
            loading = false
            if (parsed == null) {
                openFailed = true
            } else {
                settings.countOpen()
                model = parsed
                updated?.let(onRecords)
            }
        }
    }

    /** 查看页返回 / 加载中返回：一律取消后台任务，避免解析结果悄悄写库。 */
    fun close() {
        job?.cancel()
        job = null
        loading = false
        model = null
        openFailed = false
        nav.back()
    }

    /** 退出栅格 / 压缩包页：清目标再出栈，进程重建时不会停在空页。 */
    fun closeRaster() {
        rasterFile = null
        nav.back()
    }

    fun closeArchive() {
        archiveFile = null
        nav.back()
    }

    /** 退出 DWG 查看页：内核文档在查看页 dispose 时释放，这里只清目标再出栈。 */
    fun closeOda() {
        odaFile = null
        nav.back()
    }

    /** 重试当前图纸。 */
    fun retry() {
        uri?.let { open(it, name) }
    }

    private fun queryDisplayName(target: Uri): String? = runCatching {
        context.contentResolver.query(target, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()

    private companion object {
        const val TAG = "MolineDoc"
    }
}

@Composable
fun rememberLeafDocumentHost(
    repo: DrawingRepository,
    parser: ParserClient,
    settings: LeafSettingsState,
    nav: LeafNavigator,
    onRecords: (List<DrawingRecord>) -> Unit,
): LeafDocumentHost {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(repo, parser, nav) {
        LeafDocumentHost(context, scope, repo, parser, settings, nav, onRecords)
    }
}

/** 文件名兜底清洗：下载目录的 raw: Uri 末段是整条路径，直接展示会让标题变成 `raw:/sdcard/...`。 */
internal fun cleanName(raw: String): String = raw.substringAfterLast('/').removePrefix("raw:")

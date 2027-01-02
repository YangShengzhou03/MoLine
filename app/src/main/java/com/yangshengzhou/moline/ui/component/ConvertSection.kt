package com.yangshengzhou.moline.ui.component

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingConvert
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图纸转换区（原型工具箱首块）：三条转换入口 + 一行状态文本。
 *
 * 转换在 IO 线程跑（解析 + 渲染），文件落到系统「下载」目录；
 * 与查看页里的导出共用 [DrawingConvert]，不存在第二套渲染逻辑。
 */
@Composable
fun ConvertSection(
    modifier: Modifier = Modifier,
    fontResolver: ((String) -> Typeface?)? = null,
    fallbackTypeface: Typeface? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // 上一次导出成功的结果：状态行右侧的「分享」按钮用它唤起系统分享面板
    var saved by remember { mutableStateOf<DrawingConvert.Outcome.Saved?>(null) }

    fun convert(uri: Uri, target: DrawingConvert.Target) {
        if (busy) return
        busy = true
        status = null
        saved = null
        val name = displayNameOf(context, uri)
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                DrawingConvert.convert(
                    context = context,
                    source = uri,
                    name = name,
                    target = target,
                    fontResolver = fontResolver,
                    fallbackTypeface = fallbackTypeface,
                )
            }
            busy = false
            val text = when (outcome) {
                is DrawingConvert.Outcome.Saved -> {
                    saved = outcome
                    context.getString(R.string.convert_done, outcome.displayName)
                }
                DrawingConvert.Outcome.ParseFailed ->
                    context.getString(R.string.convert_failed_parse)
                DrawingConvert.Outcome.RenderFailed ->
                    context.getString(R.string.convert_failed_render)
                DrawingConvert.Outcome.Unsupported ->
                    context.getString(R.string.convert_failed_dwg_device)
                DrawingConvert.Outcome.SaveFailed -> context.getString(R.string.convert_failed_save)
            }
            status = text
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    // OpenDocument 的回调不带自定义参数，用状态记住用户点的是哪一种
    var pendingTarget by remember { mutableStateOf(DrawingConvert.Target.PDF) }
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) convert(uri, pendingTarget) }

    fun pick(target: DrawingConvert.Target) {
        if (busy) return
        pendingTarget = target
        picker.launch(arrayOf("*/*"))
    }

    Column(modifier = modifier.fillMaxWidth()) {
        LeafSectionHeader(
            title = stringResource(R.string.tools_group_convert),
            action = stringResource(R.string.tools_convert_flow),
            showArrow = false,
        )
        Spacer(Modifier.height(12.dp))
        LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
            Column {
                ConvertRow(
                    icon = Icons.Rounded.PictureAsPdf,
                    title = stringResource(R.string.tools_pdf_title),
                    desc = stringResource(R.string.tools_pdf_desc),
                    showDivider = true,
                    onClick = { pick(DrawingConvert.Target.PDF) },
                )
                ConvertRow(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = stringResource(R.string.tools_image_title),
                    desc = stringResource(R.string.tools_image_desc),
                    showDivider = true,
                    onClick = { pick(DrawingConvert.Target.PNG) },
                )
                ConvertRow(
                    icon = Icons.Rounded.Hd,
                    title = stringResource(R.string.tools_hd_title),
                    desc = stringResource(R.string.tools_hd_desc),
                    onClick = { pick(DrawingConvert.Target.PNG_HD) },
                )
            }
        }
        val text = status
        val exported = saved
        if (busy || text != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LeafSpacing.ScreenH, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (busy) stringResource(R.string.convert_running) else text.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (busy) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.weight(1f),
                )
                if (!busy && exported != null) {
                    TextButton(onClick = { shareExport(context, exported) }) {
                        Text(text = stringResource(R.string.convert_share))
                    }
                }
            }
        }
    }
}

/** 把刚导出的文件交给系统分享面板；本机没有可接收的应用时如实提示。 */
private fun shareExport(context: android.content.Context, saved: DrawingConvert.Outcome.Saved) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = saved.mime
        putExtra(Intent.EXTRA_STREAM, saved.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.convert_share)),
        )
    }.onFailure {
        Toast.makeText(context, R.string.convert_share_failed, Toast.LENGTH_SHORT).show()
    }
}

/** 单条转换入口：图标 + 标题 + 一句话说明，与下方计算入口同一套行样式。 */
@Composable
private fun ConvertRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    showDivider: Boolean = false,
    onClick: () -> Unit,
) {
    Column {
        if (showDivider) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = LeafSpacing.CardInner, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeafTintedIconCircle(icon = icon, circleSize = 40, iconSize = 20)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = LeafType.RowTitle)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** SAF 文档展示名：取不到就退回路径末段。 */
private fun displayNameOf(context: android.content.Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.let { return it }
                }
            }
    }
    return uri.lastPathSegment ?: "drawing"
}

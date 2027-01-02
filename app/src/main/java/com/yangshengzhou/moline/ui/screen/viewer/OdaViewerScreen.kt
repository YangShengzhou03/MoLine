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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingConvert
import com.yangshengzhou.moline.oda.OdaKernel
import com.yangshengzhou.moline.oda.OdaView
import com.yangshengzhou.moline.ui.component.EmptyState
import com.yangshengzhou.moline.ui.theme.LeafRadius
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** ODA 看图页的内部状态：加载中 / 已就绪（含布局表）/ 打开失败（含失败原因）。 */
private sealed interface OdaUiState {
    data object Loading : OdaUiState
    data class Ready(val layouts: List<String>, val layoutIndex: Int) : OdaUiState
    data class Failed(val reason: String?) : OdaUiState
}

/**
 * DWG 看图页：ODA 内核（libmodou_jni）负责打开与出图，提供平移、缩放、适应视图、布局切换与出图。
 * 内核不导出实体，因此图层树、拾取、测距等依赖 DrawingModel 的能力在此页不提供。
 */
@Composable
fun OdaViewerScreen(
    file: File?,
    name: String,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var retry by remember(file?.absolutePath) { mutableIntStateOf(0) }
    var state by remember(file?.absolutePath, retry) { mutableStateOf<OdaUiState>(OdaUiState.Loading) }
    val view = remember(file?.absolutePath, retry) { OdaView(context) }
    var showMenu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    fun export(target: DrawingConvert.Target) {
        val f = file ?: return
        if (exporting) return
        exporting = true
        val restoreLayout = (state as? OdaUiState.Ready)?.layoutIndex ?: -1
        state = OdaUiState.Loading
        scope.launch {
            try {
                // 内核同一时刻只持有一张图：先让看图页释放全局锁，离屏出图后再恢复
                val released = CompletableDeferred<Unit>()
                view.suspendKernel(f.absolutePath) { released.complete(Unit) }
                released.await()
                val outcome = withContext(Dispatchers.IO) {
                    DrawingConvert.convertFile(context.applicationContext, f, name, target)
                }
                val msg = when (outcome) {
                    is DrawingConvert.Outcome.Saved ->
                        context.getString(R.string.convert_done, outcome.displayName)
                    DrawingConvert.Outcome.Unsupported -> context.getString(R.string.convert_failed_dwg_device)
                    DrawingConvert.Outcome.ParseFailed -> context.getString(R.string.convert_failed_parse)
                    DrawingConvert.Outcome.RenderFailed -> context.getString(R.string.convert_failed_render)
                    DrawingConvert.Outcome.SaveFailed -> context.getString(R.string.convert_failed_save)
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } finally {
                // 出图失败或协程被取消都必须恢复内核，否则本页永久停在加载中
                exporting = false
                view.resumeKernel(f.absolutePath, restoreLayout)
            }
        }
    }

    DisposableEffect(view, file?.absolutePath, retry) {
        view.onState = { loaded ->
            state = when (loaded) {
                is OdaView.State.Ready -> OdaUiState.Ready(loaded.layouts, loaded.layoutIndex)
                is OdaView.State.Failed -> OdaUiState.Failed(loaded.reason)
            }
        }
        val path = file?.absolutePath
        if (path != null && OdaKernel.abiSupported) view.open(path)
        onDispose {
            view.onState = null
            view.release()
        }
    }

    val ready = state as? OdaUiState.Ready
    val failed = state as? OdaUiState.Failed
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cancel),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = name.ifEmpty { stringResource(R.string.unnamed_drawing) },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
                    ),
                    tint = if (isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.more_menu),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_pdf)) },
                        enabled = !exporting,
                        onClick = {
                            showMenu = false
                            export(DrawingConvert.Target.PDF)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_png)) },
                        enabled = !exporting,
                        onClick = {
                            showMenu = false
                            export(DrawingConvert.Target.PNG)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_hd)) },
                        enabled = !exporting,
                        onClick = {
                            showMenu = false
                            export(DrawingConvert.Target.PNG_HD)
                        },
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !OdaKernel.abiSupported -> EmptyState(
                    title = stringResource(R.string.oda_unsupported_title),
                    hint = stringResource(R.string.oda_unsupported_hint),
                    actionLabel = stringResource(R.string.back),
                    onAction = onBack,
                    modifier = Modifier.fillMaxSize(),
                )

                failed != null -> EmptyState(
                    title = stringResource(R.string.open_failed),
                    hint = failed.reason ?: stringResource(R.string.oda_open_failed_hint),
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = { retry++ },
                    modifier = Modifier.fillMaxSize(),
                )

                else -> AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            }
            if (exporting) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).size(22.dp),
                )
            }
            if (state == OdaUiState.Loading && file != null && OdaKernel.abiSupported) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.oda_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (ready != null) {
            OdaToolBar(
                layouts = ready.layouts,
                layoutIndex = ready.layoutIndex,
                onFit = { view.fitToExtents() },
                onLayout = { index ->
                    state = ready.copy(layoutIndex = index)
                    view.setLayout(index)
                },
            )
        }
    }
}

@Composable
private fun OdaToolBar(
    layouts: List<String>,
    layoutIndex: Int,
    onFit: () -> Unit,
    onLayout: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLayouts by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OdaToolButton(stringResource(R.string.viewer_tool_fit), Icons.Rounded.Fullscreen, onFit)
            if (layouts.size > 1) {
                Box {
                    OdaToolButton(stringResource(R.string.viewer_tool_layout), Icons.Rounded.Layers) {
                        showLayouts = true
                    }
                    DropdownMenu(expanded = showLayouts, onDismissRequest = { showLayouts = false }) {
                        layouts.forEachIndexed { index, layout ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        layout,
                                        color = if (index == layoutIndex) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                },
                                onClick = {
                                    showLayouts = false
                                    onLayout(index)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OdaToolButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .clip(LeafRadius.Control)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

package com.yangshengzhou.moline.ui.screen

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.EmptyState
import com.yangshengzhou.moline.ui.LeafFileCard
import com.yangshengzhou.moline.ui.ThumbImage
import com.yangshengzhou.moline.ui.formatRecordTime
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 首页 = 图纸库（主流瀑布流风格）：
 * 品牌标题 + 搜索入口一行，居中双页签（最近 / 收藏，选中带品牌蓝指示条），
 * 胶囊格式筛选条，双列白卡文件卡片置于灰底画布之上。
 * 长按卡片直接进入多选模式，底部操作栏（收藏 / 分享 / 转PDF / 删除）占据原导航栏位置；
 * 点击搜索进入独立搜索页；打开图纸进入全屏查看页（底栏隐藏）。
 */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    recents: List<DrawingRecord>,
    favorites: List<DrawingRecord>,
    client: ParserClient,
    onOpen: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenRecord: (DrawingRecord) -> Unit,
    onBatchShare: (List<DrawingRecord>) -> Unit = {},
    onBatchRemove: (List<DrawingRecord>) -> Unit = {},
    onBatchExportPdf: (List<DrawingRecord>) -> Unit = {},
    onBatchFavorite: (List<DrawingRecord>) -> Unit = {},
    /** 多选模式进入/退出回调：宿主据此隐藏底部导航栏。 */
    onSelectionModeChange: (Boolean) -> Unit = {},
) {
    var feed by rememberSaveable { mutableStateOf(FeedTab.RECENT) }
    var formatFilter by rememberSaveable { mutableStateOf<String?>(null) }
    // 多选模式：uri 集合记录选中项（瞬态状态，不需跨进程恢复）
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    // 批量删除确认
    var showBatchRemove by rememberSaveable { mutableStateOf(false) }

    val source = remember(recents, favorites, feed) {
        if (feed == FeedTab.RECENT) recents else favorites
    }
    val list = remember(source, formatFilter) {
        if (formatFilter == null) {
            source
        } else {
            source.filter { it.name.substringAfterLast('.').uppercase() == formatFilter }
        }
    }
    val selectedRecords = remember(list, selected) { list.filter { it.uri in selected } }

    // 多选状态变化上报宿主（隐藏/恢复底部导航）
    LaunchedEffect(selectionMode) {
        onSelectionModeChange(selectionMode)
    }

    fun enterSelection(uri: String) {
        selectionMode = true
        selected = setOf(uri)
    }

    fun toggleSelect(uri: String) {
        selected = if (uri in selected) selected - uri else selected + uri
    }

    fun exitSelection() {
        selectionMode = false
        selected = emptySet()
        showBatchRemove = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        if (selectionMode) {
            // 多选顶栏：左侧「全选」，中间已选计数，右侧「取消」
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LeafSpacing.ScreenH, vertical = 4.dp),
            ) {
                TextButton(
                    onClick = { selected = list.map { it.uri }.toSet() },
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    Text(stringResource(R.string.select_all))
                }
                Text(
                    text = stringResource(R.string.selected_count, selected.size),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center),
                )
                TextButton(
                    onClick = { exitSelection() },
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        } else {
            // 紧凑顶栏：居中双页签 + 右侧搜索入口，同一行（ADR-026，无品牌标题）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LeafSpacing.ScreenH, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FeedTab(
                        text = stringResource(R.string.home_feed_recent),
                        active = feed == FeedTab.RECENT,
                        onClick = { feed = FeedTab.RECENT },
                    )
                    Spacer(Modifier.width(28.dp))
                    FeedTab(
                        text = stringResource(R.string.tab_favorite),
                        active = feed == FeedTab.FAVORITE,
                        onClick = { feed = FeedTab.FAVORITE },
                    )
                }
                IconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.action_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // 格式筛选条（胶囊片：选中浅蓝底蓝字，未选中灰底灰字）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(
                        start = LeafSpacing.ScreenH,
                        end = LeafSpacing.ScreenH,
                        top = 2.dp,
                        bottom = 6.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    text = stringResource(R.string.home_filter_all),
                    selected = formatFilter == null,
                    onClick = { formatFilter = null },
                )
                FilterChip(
                    text = stringResource(R.string.home_filter_dwg),
                    selected = formatFilter == "DWG",
                    onClick = { formatFilter = "DWG" },
                )
                FilterChip(
                    text = stringResource(R.string.home_filter_dxf),
                    selected = formatFilter == "DXF",
                    onClick = { formatFilter = "DXF" },
                )
            }
        }
        if (list.isEmpty()) {
            EmptyState(
                title = stringResource(
                    if (feed == FeedTab.RECENT) R.string.recents_empty else R.string.favorites_empty,
                ),
                hint = stringResource(
                    if (feed == FeedTab.RECENT) R.string.recents_empty_hint else R.string.favorites_empty_hint,
                ),
                icon = if (feed == FeedTab.RECENT) Icons.Rounded.Description else Icons.Rounded.StarBorder,
                actionLabel = stringResource(R.string.open_drawing),
                onAction = onOpen,
                modifier = Modifier.weight(1f),
            )
        } else {
            Column(modifier = Modifier.weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = LeafSpacing.ScreenH,
                        end = LeafSpacing.ScreenH,
                        top = 8.dp,
                        bottom = LeafSpacing.ContentBottom,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(LeafSpacing.GridGutter),
                    verticalArrangement = Arrangement.spacedBy(LeafSpacing.GridGutter),
                ) {
                    items(list, key = { it.uri }) { record ->
                        Box {
                            LeafFileCard(
                                fileName = record.name,
                                timeText = formatRecordTime(record.lastOpened),
                                selectionMode = selectionMode,
                                selected = record.uri in selected,
                                thumbnail = {
                                    ThumbImage(
                                        uri = record.uri,
                                        contentDescription = record.name,
                                        client = client,
                                    )
                                },
                                onClick = {
                                    if (selectionMode) toggleSelect(record.uri) else onOpenRecord(record)
                                },
                                onLongClick = if (selectionMode) null else ({ enterSelection(record.uri) }),
                            )
                        }
                    }
                }
                if (selectionMode) {
                    SelectionActionBar(
                        enabled = selected.isNotEmpty(),
                        // 已收藏的项再「收藏」无意义，全部已收藏时禁用该项
                        favoriteEnabled = selectedRecords.any { !it.favorite },
                        onFavorite = { onBatchFavorite(selectedRecords) },
                        onShare = { onBatchShare(selectedRecords) },
                        onExportPdf = { onBatchExportPdf(selectedRecords) },
                        onRemove = { showBatchRemove = true },
                    )
                }
            }
        }
    }

    if (showBatchRemove) {
        AlertDialog(
            onDismissRequest = { showBatchRemove = false },
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.batch_remove_confirm, selected.size)) },
            confirmButton = {
                TextButton(onClick = {
                    showBatchRemove = false
                    onBatchRemove(selectedRecords)
                    exitSelection()
                }) { Text(stringResource(R.string.batch_remove_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRemove = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/**
 * 多选操作栏：占据底部导航栏位置（宿主已隐藏导航）。
 * 顺序按「先轻后重」：收藏（无损）→ 分享 → 转 PDF（导出）→ 删除（破坏性操作放最右，
 * 远离拇指常用区，且需二次确认）。四项等宽，图标 + 短标签。
 */
@Composable
private fun SelectionActionBar(
    enabled: Boolean,
    favoriteEnabled: Boolean,
    onFavorite: () -> Unit,
    onShare: () -> Unit,
    onExportPdf: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            SelectionAction(Icons.Rounded.Star, R.string.batch_favorite, favoriteEnabled, Modifier.weight(1f), onFavorite)
            SelectionAction(Icons.Rounded.Share, R.string.batch_share, enabled, Modifier.weight(1f), onShare)
            SelectionAction(Icons.Rounded.PictureAsPdf, R.string.batch_export_pdf, enabled, Modifier.weight(1f), onExportPdf)
            SelectionAction(Icons.Rounded.DeleteOutline, R.string.batch_remove, enabled, Modifier.weight(1f), onRemove)
        }
    }
}

/** 多选操作项：图标 + 文字，整格可点；未启用时置灰。 */
@Composable
private fun SelectionAction(
    icon: ImageVector,
    @StringRes labelRes: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private enum class FeedTab { RECENT, FAVORITE }

/** 居中页签项：文字 + 选中指示条（品牌蓝，宽 24dp），颜色与指示条均带过渡动画。 */
@Composable
private fun FeedTab(text: String, active: Boolean, onClick: () -> Unit) {
    val textColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "feedTabText",
    )
    // 与底栏页签一致：关闭默认矩形 ripple，选中态反馈交给文字颜色与指示条动画
    val interaction = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp),
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = textColor,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(3.dp)
                .background(
                    if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(2.dp),
                ),
        )
    }
}

/** 格式筛选片：胶囊形，选中浅墨底墨字，未选中灰底灰字（主流 App 分段筛选样式）；关闭 ripple 与全局规范一致。 */
@Composable
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = LeafRadius.Capsule,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

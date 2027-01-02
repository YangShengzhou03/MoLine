package com.yangshengzhou.moline.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.component.EmptyState
import com.yangshengzhou.moline.ui.component.LeafFileRow
import com.yangshengzhou.moline.ui.component.LeafListMetrics
import com.yangshengzhou.moline.ui.component.LeafQuickCard
import com.yangshengzhou.moline.ui.component.LeafRowActions
import com.yangshengzhou.moline.ui.component.LeafSearchRow
import com.yangshengzhou.moline.ui.component.LeafSectionHeader
import com.yangshengzhou.moline.ui.component.LeafSwipeRow
import com.yangshengzhou.moline.ui.component.LeafVipBanner
import com.yangshengzhou.moline.ui.component.ThumbImage
import com.yangshengzhou.moline.ui.component.formatBytesCompact
import com.yangshengzhou.moline.ui.component.formatOf
import com.yangshengzhou.moline.ui.component.formatRecordMoment
import com.yangshengzhou.moline.ui.theme.LeafColors
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 刷新指示器最短停留时长：本地读取极快，避免一闪而过看不清。 */
private const val MinRefreshMs = 420L

/**
 * 文件页：搜索/加号（常驻头部）→ VIP 横幅 → 三色快捷卡 → 「最近打开」文件行列表。
 *
 * 搜索栏固定在页顶，下方内容独立滚动（LazyColumn 裁剪边界即搜索栏下沿）；
 * 列表顶部下拉可刷新记录（重读记录表并校正文件体积）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    records: List<DrawingRecord>,
    client: ParserClient,
    onOpen: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAll: () -> Unit,
    onOpenRecord: (DrawingRecord) -> Unit,
    onDeleteRecord: (DrawingRecord) -> Unit,
    onToggleFavorite: (DrawingRecord) -> Unit,
    /** 下拉刷新：重读记录表并校正文件体积。 */
    onRefresh: suspend () -> Unit,
    onOpenVip: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 左滑展开的记录 uri；同时只允许一行展开，操作后回到收起
    var openRecord by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // 列表一开始滚动就收起已展开的行
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) openRecord = null
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LeafColors.topMist())
            .statusBarsPadding(),
    ) {
        // 常驻头部：搜索栏不随页面滚动
        Column(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(LeafSizes.HeaderGap))
            LeafSearchRow(
                hint = stringResource(R.string.home_search_hint),
                onSearch = onOpenSearch,
                onAdd = onOpen,
                addDescription = stringResource(R.string.open_drawing),
            )
            // 列表裁剪边界与搜索栏之间留 8dp，滚动时内容不会紧贴胶囊
            Spacer(Modifier.height(8.dp))
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                if (refreshing) return@PullToRefreshBox
                refreshing = true
                scope.launch {
                    onRefresh()
                    // 本地刷新几乎瞬时完成，补足可见时长再收起指示器
                    delay(MinRefreshMs)
                    refreshing = false
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentPadding = PaddingValues(bottom = LeafSpacing.ContentBottom),
            ) {
                item("vip") {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        LeafVipBanner(
                            badge = stringResource(R.string.home_vip_badge),
                            headline = stringResource(R.string.home_vip_headline),
                            subtitle = stringResource(R.string.home_vip_subtitle),
                            ribbon = stringResource(R.string.home_vip_ribbon),
                            onClick = onOpenVip,
                        )
                        Spacer(Modifier.height(LeafSizes.HeaderGap))
                    }
                }
                item("quick") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = LeafSpacing.ScreenH),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LeafQuickCard(
                            icon = Icons.Rounded.AutoFixHigh,
                            label = stringResource(R.string.home_quick_ai),
                            gradient = LeafColors.MintGradient,
                            vip = true,
                            vipLabel = stringResource(R.string.home_ai_pending),
                            modifier = Modifier
                                .weight(1f)
                                .height(LeafSizes.QuickH),
                            onClick = onOpenAi,
                        )
                        LeafQuickCard(
                            icon = Icons.Rounded.PhotoLibrary,
                            label = stringResource(R.string.home_quick_view),
                            gradient = LeafColors.SkyGradient,
                            modifier = Modifier
                                .weight(1f)
                                .height(LeafSizes.QuickH),
                            onClick = onOpen,
                        )
                        LeafQuickCard(
                            icon = Icons.Rounded.FolderCopy,
                            label = stringResource(R.string.home_quick_convert),
                            gradient = LeafColors.AmberGradient,
                            modifier = Modifier
                                .weight(1f)
                                .height(LeafSizes.QuickH),
                            onClick = onOpenTools,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                item("recent") {
                    LeafSectionHeader(
                        title = stringResource(R.string.home_recent),
                        action = stringResource(R.string.home_all_list),
                        onAction = onOpenAll,
                    )
                    Spacer(Modifier.height(LeafListMetrics.BeforeFirstRow))
                }
                if (records.isEmpty()) {
                    item("empty") {
                        EmptyState(
                            title = stringResource(R.string.recents_empty),
                            hint = stringResource(R.string.recents_empty_hint),
                            actionLabel = stringResource(R.string.open_drawing),
                            onAction = onOpen,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = LeafSpacing.ScreenH),
                        )
                    }
                } else {
                    items(records, key = { it.uri }) { record ->
                        // 左滑揭示「收藏 / 删除」；删除只移除记录，不动磁盘上的图纸
                        LeafSwipeRow(
                            open = openRecord == record.uri,
                            onOpenChange = { isOpen -> openRecord = if (isOpen) record.uri else null },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(LeafSizes.FileRowH)
                                .padding(horizontal = LeafSpacing.ScreenH),
                            actions = {
                                LeafRowActions(
                                    favorite = record.favorite,
                                    onToggleFavorite = {
                                        openRecord = null
                                        onToggleFavorite(record)
                                    },
                                    onDelete = {
                                        openRecord = null
                                        onDeleteRecord(record)
                                    },
                                )
                            },
                        ) {
                            LeafFileRow(
                                name = record.name,
                                meta = fileMeta(record),
                                format = formatOf(record.name),
                                favorite = record.favorite,
                                thumbnail = {
                                    ThumbImage(
                                        uri = record.uri,
                                        contentDescription = record.name,
                                        client = client,
                                    )
                                },
                                // 已展开时点一下先收起，再点才进入图纸
                                onClick = {
                                    if (openRecord == record.uri) {
                                        openRecord = null
                                    } else {
                                        onOpenRecord(record)
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(LeafListMetrics.RowGap))
                    }
                }
            }
        }
    }
}

/** 「2.50MB · 今天 22:00 新添加」：体积查不到时只保留时间，避免出现「0B ·」。 */
@Composable
private fun fileMeta(record: DrawingRecord): String {
    val moment = formatRecordMoment(record.lastOpened)
    val size = if (record.sizeBytes > 0) formatBytesCompact(record.sizeBytes) else ""
    val tail = stringResource(R.string.home_new_added, moment)
    return if (size.isEmpty()) tail else "$size · $tail"
}

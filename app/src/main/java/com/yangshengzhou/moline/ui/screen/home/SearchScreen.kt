package com.yangshengzhou.moline.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.component.EmptyState
import com.yangshengzhou.moline.ui.component.LeafFileRow
import com.yangshengzhou.moline.ui.component.LeafListMetrics
import com.yangshengzhou.moline.ui.component.LeafRowActions
import com.yangshengzhou.moline.ui.component.LeafSwipeRow
import com.yangshengzhou.moline.ui.component.LeafTopBar
import com.yangshengzhou.moline.ui.component.ThumbImage
import com.yangshengzhou.moline.ui.component.formatOf
import com.yangshengzhou.moline.ui.component.formatRecordMeta
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 图纸库页：顶部返回 + 输入框，输入关键字即时过滤已打开过的图纸。
 * 关键词为空时即为全部图纸列表（含最近 10 条搜索历史，点击回填、可一键清除）；
 * 记录时机 = 点开某条结果时。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    records: List<DrawingRecord>,
    client: ParserClient,
    /** 搜索历史（最新在前，由宿主持久化）。 */
    history: List<String>,
    onBack: () -> Unit,
    onOpenRecord: (DrawingRecord) -> Unit,
    /** 图纸库为空时从空态直接打开文件。 */
    onOpenFile: () -> Unit,
    /** 删除记录（只动最近打开列表，不动磁盘文件）。 */
    onDeleteRecord: (DrawingRecord) -> Unit,
    /** 收藏状态切换。 */
    onToggleFavorite: (DrawingRecord) -> Unit,
    /** 记录一条搜索关键词（键盘搜索 / 打开结果时触发）。 */
    onRecordQuery: (String) -> Unit,
    /** 清空搜索历史。 */
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // 左滑展开的记录 uri；同时只允许一行展开，操作后回到收起
    var openRecord by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // 列表一开始滚动就收起已展开的行
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) openRecord = null
    }
    val keyword = query.trim()
    // 关键词为空时列表即全部图纸（图纸库语义），非空时按名称过滤
    val results = remember(keyword, records) {
        if (keyword.isEmpty()) records
        else records.filter { it.name.contains(keyword, ignoreCase = true) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        LeafTopBar(
            title = "",
            flat = true,
            navigation = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            },
            titleContent = {
                // 胶囊搜索框：灰底圆角 + 内嵌搜索图标（主流 App 搜索页样式）
                Surface(
                    shape = LeafRadius.Capsule,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { if (keyword.isNotEmpty()) onRecordQuery(keyword) },
                        ),
                        textStyle = TextStyle(fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
                        decorationBox = { inner ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Box {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.home_search_hint),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    inner()
                                }
                            }
                        },
                    )
                }
            },
            actions = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = LeafSpacing.ScreenH),
            contentPadding = PaddingValues(bottom = LeafSpacing.ContentBottom),
        ) {
            // 空关键词 = 图纸库：先给历史，再列全部记录
            if (keyword.isEmpty() && history.isNotEmpty()) {
                item("history") {
                    HistoryBlock(
                        history = history,
                        onPick = { query = it },
                        onClear = onClearHistory,
                    )
                }
            }
            // 空态下不再显示「0 条」计数，避免与空态文案重复
            if (results.isNotEmpty()) {
                item("count") {
                    Text(
                        text = if (keyword.isEmpty()) {
                            stringResource(R.string.search_all_count, results.size)
                        } else {
                            pluralStringResource(R.plurals.search_result_count, results.size, results.size)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                }
            }
            if (results.isEmpty()) {
                item("empty") {
                    EmptyState(
                        title = if (keyword.isEmpty()) {
                            stringResource(R.string.recents_empty)
                        } else {
                            stringResource(R.string.search_empty)
                        },
                        hint = if (keyword.isEmpty()) {
                            stringResource(R.string.recents_empty_hint)
                        } else {
                            stringResource(R.string.search_empty_hint)
                        },
                        icon = Icons.Rounded.Description,
                        actionLabel = if (keyword.isEmpty()) stringResource(R.string.open_drawing) else null,
                        onAction = if (keyword.isEmpty()) onOpenFile else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                items(results, key = { it.uri }) { record ->
                    // 左滑揭示「收藏 / 删除」；删除只移除记录，不动磁盘上的图纸
                    LeafSwipeRow(
                        open = openRecord == record.uri,
                        onOpenChange = { isOpen -> openRecord = if (isOpen) record.uri else null },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(LeafSizes.FileRowH),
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
                            meta = formatRecordMeta(record.lastOpened, record.sizeBytes),
                            format = formatOf(record.name),
                            favorite = record.favorite,
                            thumbnail = {
                                ThumbImage(
                                    uri = record.uri,
                                    contentDescription = record.name,
                                    client = client,
                                )
                            },
                            // 已展开时点一下先收起；未展开时打开结果视为一次有效搜索
                            onClick = {
                                if (openRecord == record.uri) {
                                    openRecord = null
                                } else {
                                    if (keyword.isNotEmpty()) onRecordQuery(keyword)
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

/** 搜索历史块：标题行（历史图标 + 清除）+ 胶囊片流式排列，点击回填关键词。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryBlock(
    history: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.search_history_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.action_clear),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear,
                    )
                    .padding(12.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            history.forEach { item ->
                HistoryChip(text = item, onClick = { onPick(item) })
            }
        }
    }
}

/** 搜索历史胶囊片：灰底圆角 + 单条历史词，点击回填输入框；触控高度 ≥36dp，关闭 ripple。 */
@Composable
private fun HistoryChip(text: String, onClick: () -> Unit) {
    Surface(
        shape = LeafRadius.Capsule,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}


package com.yangshengzhou.moline.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.EmptyState
import com.yangshengzhou.moline.ui.LeafGroupCard
import com.yangshengzhou.moline.ui.LeafRowDivider
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.ThumbImage
import com.yangshengzhou.moline.ui.formatOf
import com.yangshengzhou.moline.ui.formatRecordTime
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 搜索页（独立页面，抖音式）：顶部返回 + 输入框，实时过滤已打开过的图纸。
 * 空关键词时展示搜索历史（最近 10 条胶囊片，点击回填、可一键清除）；
 * 记录时机 = 点键盘搜索键或点开某条结果。
 * 由 [com.yangshengzhou.moline.MainActivity] 以页面态承载，打开时隐藏底栏。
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
    /** 记录一条搜索关键词（键盘搜索 / 打开结果时触发）。 */
    onRecordQuery: (String) -> Unit,
    /** 清空搜索历史。 */
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val keyword = query.trim()
    val results = remember(keyword, records) {
        if (keyword.isEmpty()) {
            emptyList()
        } else {
            records.filter { it.name.contains(keyword, ignoreCase = true) }
        }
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

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                keyword.isEmpty() && history.isNotEmpty() -> {
                    // 搜索历史区：标题行（历史图标 + 清除）+ 胶囊片流式排列，点击回填关键词
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = LeafSpacing.ScreenH, vertical = 8.dp),
                    ) {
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
                                        onClick = onClearHistory,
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
                                HistoryChip(text = item, onClick = { query = item })
                            }
                        }
                    }
                }

                keyword.isEmpty() -> EmptyState(
                    title = stringResource(R.string.search_hint_title),
                    hint = stringResource(R.string.search_hint_body),
                    icon = Icons.Rounded.Search,
                    modifier = Modifier.fillMaxSize(),
                )

                results.isEmpty() -> EmptyState(
                    title = stringResource(R.string.search_empty),
                    hint = stringResource(R.string.search_empty_hint),
                    icon = Icons.Rounded.Search,
                    modifier = Modifier.fillMaxSize(),
                )

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = stringResource(R.string.search_result_count, results.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = LeafSpacing.ScreenH,
                            top = 8.dp,
                            bottom = 2.dp,
                        ),
                    )
                    // 结果行统一收进白色圆角卡片，与灰底画布分层
                    LeafGroupCard(modifier = Modifier.padding(start = LeafSpacing.ScreenH, end = LeafSpacing.ScreenH, bottom = 16.dp)) {
                        LazyColumn {
                            itemsIndexed(results, key = { _, record -> record.uri }) { index, record ->
                                if (index > 0) LeafRowDivider()
                                RecordRow(
                                    record = record,
                                    client = client,
                                    // 打开结果视为一次有效搜索：先记录关键词再进入查看页
                                    onOpen = {
                                        onRecordQuery(keyword)
                                        onOpenRecord(record)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 搜索结果行：文件名 + 时间 + 格式标签。 */
@Composable
private fun RecordRow(
    record: DrawingRecord,
    client: ParserClient,
    onOpen: (DrawingRecord) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(record) }
            .padding(horizontal = LeafSpacing.ScreenH, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThumbImage(
            uri = record.uri,
            contentDescription = null,
            client = client,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = record.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = formatRecordTime(record.lastOpened),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        FormatTag(record.name)
    }
}

@Composable
private fun FormatTag(name: String) {
    val format = formatOf(name)
    if (format == "FILE") return
    Surface(
        shape = LeafRadius.Capsule,
        color = MaterialTheme.colorScheme.primary,
    ) {
        Text(
            text = format,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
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

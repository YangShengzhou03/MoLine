package com.yangshengzhou.moline.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.EmptyState
import com.yangshengzhou.moline.ui.LeafFileCard
import com.yangshengzhou.moline.ui.ThumbImage
import com.yangshengzhou.moline.ui.formatRecordTime
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 收藏页：顶部操作栏 + 双列文件卡片网格。
 * 卡片无角标，保持封面干净；长按弹出「取消收藏」菜单（与首页长按交互一致）。
 */
@Composable
fun FavoritesScreen(
    favorites: List<DrawingRecord>,
    client: ParserClient,
    onOpenFile: () -> Unit,
    onOpen: (DrawingRecord) -> Unit,
    onUnfavorite: (DrawingRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 长按菜单目标记录；null 表示关闭
    var menuRecord by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // 扁平顶栏：仅居中「收藏」标题，融入灰底画布（ADR-026），无右侧按钮
        LeafTopBar(title = stringResource(R.string.tab_favorite), flat = true)
        if (favorites.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.favorites_empty),
                hint = stringResource(R.string.favorites_empty_hint),
                icon = Icons.Rounded.StarBorder,
                actionLabel = stringResource(R.string.open_drawing),
                onAction = onOpenFile,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = LeafSpacing.ScreenH,
                    end = LeafSpacing.ScreenH,
                    top = 8.dp,
                    bottom = LeafSpacing.ContentBottom,
                ),
                horizontalArrangement = Arrangement.spacedBy(LeafSpacing.GridGutter),
                verticalArrangement = Arrangement.spacedBy(LeafSpacing.GridGutter),
            ) {
                items(favorites, key = { it.uri }) { record ->
                    Box {
                        LeafFileCard(
                            fileName = record.name,
                            timeText = formatRecordTime(record.lastOpened),
                            thumbnail = {
                                ThumbImage(
                                    uri = record.uri,
                                    contentDescription = record.name,
                                    client = client,
                                )
                            },
                            onClick = { onOpen(record) },
                            onLongClick = { menuRecord = record.uri },
                        )
                        // 长按操作菜单：取消收藏
                        DropdownMenu(
                            expanded = menuRecord == record.uri,
                            onDismissRequest = { menuRecord = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_unfavorite)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.StarBorder,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                onClick = {
                                    menuRecord = null
                                    onUnfavorite(record)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.yangshengzhou.moline.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.theme.LeafColors
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafType
import kotlin.math.roundToInt

/** 左滑操作块宽度：两个操作块共 2 倍，即整行最大可揭示距离。 */
private val LeafRowActionWidth = 72.dp

/**
 * 文件行（「最近打开」「全部图纸」「搜索结果」共用）：白条 + 左侧深色缩略图 +
 * 文件名/元信息 + 右侧格式角标。整行高度固定 [LeafSizes.FileRowH]，列表密度一致。
 * 行本身为直角矩形，左滑时内容与操作区无缝衔接（见 [LeafSwipeRow]）；
 * 长按不响应，避免与左滑、点击进入混淆。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LeafFileRow(
    name: String,
    meta: String,
    format: String,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    thumbnail: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(onClick = onClick, onLongClick = {}),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(LeafSizes.Thumb)
                    .clip(RoundedCornerShape(8.dp))
                    .background(LeafColors.ThumbBg),
                contentAlignment = Alignment.Center,
            ) {
                thumbnail?.invoke()
            }
            Spacer(Modifier.width(13.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = LeafType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = meta,
                    style = LeafType.Desc,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            // 收藏状态在列表里可见，左滑后也能确认当前态
            if (favorite) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = stringResource(R.string.action_unfavorite),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            if (format.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = format,
                        style = LeafType.Badge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

/**
 * 左滑操作区：贴在行右侧，「收藏 / 取消收藏」+「删除」，直角方块与行等高。
 */
@Composable
fun LeafRowActions(
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.End,
    ) {
        LeafRowAction(
            icon = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            label = stringResource(if (favorite) R.string.action_unfavorite else R.string.action_favorite),
            container = LeafColors.Amber,
            onClick = onToggleFavorite,
        )
        LeafRowAction(
            icon = Icons.Rounded.DeleteOutline,
            label = stringResource(R.string.action_delete),
            container = MaterialTheme.colorScheme.error,
            onClick = onDelete,
        )
    }
}

@Composable
private fun LeafRowAction(
    icon: ImageVector,
    label: String,
    container: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(LeafRowActionWidth)
            .fillMaxHeight()
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(text = label, style = LeafType.Badge, color = Color.White, maxLines = 1)
        }
    }
}

/**
 * 左滑揭示操作：内容层可向左拖动，露出底层 [actions]，松手按位移吸附开/合。
 * [open] 由列表页统一管理（同时只展开一行），外部状态变化时自动回弹。
 */
@Composable
fun LeafSwipeRow(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val revealPx = with(LocalDensity.current) { (LeafRowActionWidth * 2).toPx() }
    val offsetX = remember { mutableFloatStateOf(0f) }
    // 吸附目标：外部展开态与松手判定都会改写它
    val targetX = remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val currentOpen by rememberUpdatedState(open)

    LaunchedEffect(open) {
        targetX.floatValue = if (open) -revealPx else 0f
    }

    // 唯一的动画出口：目标或拖拽态变化会重启本效应并取消上一段动画，避免多处写偏移互相抢
    LaunchedEffect(targetX.floatValue, dragging) {
        if (dragging) return@LaunchedEffect
        animate(
            offsetX.floatValue,
            targetX.floatValue,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
        ) { value, _ ->
            offsetX.floatValue = value
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        Box(modifier = Modifier.matchParentSize()) { actions() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(offsetX.floatValue.roundToInt(), 0) }
                .pointerInput(revealPx) {
                    // 本次手势开始时该行的展开态，取消时用它还原
                    var openBeforeDrag = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragging = true
                            openBeforeDrag = currentOpen
                            // 一动手就占位，其它行随即收起，不会两行同时半开
                            if (!openBeforeDrag) onOpenChange(true)
                        },
                        onDragCancel = {
                            dragging = false
                            targetX.floatValue = if (openBeforeDrag) -revealPx else 0f
                            if (currentOpen != openBeforeDrag) onOpenChange(openBeforeDrag)
                        },
                        onDragEnd = {
                            dragging = false
                            val shouldOpen = offsetX.floatValue < -revealPx * 0.45f
                            targetX.floatValue = if (shouldOpen) -revealPx else 0f
                            if (shouldOpen != currentOpen) onOpenChange(shouldOpen)
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        offsetX.floatValue = (offsetX.floatValue + dragAmount).coerceIn(-revealPx, 0f)
                    }
                },
        ) {
            content()
        }
    }
}

/**
 * 长按操作菜单（收藏网格卡片用）：右对齐到所在卡片右缘，默认在下方展开，贴底时自动翻到上方。
 * 提供「收藏 / 取消收藏」与「删除」，删除只移除记录、不动磁盘文件。
 */
@Composable
fun LeafRecordMenu(
    expanded: Boolean,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    if (!expanded) return
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    val provider = remember(margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                // 菜单右缘对齐锚点右缘，只受屏幕边距约束
                val rightLimit = (windowSize.width - popupContentSize.width - margin)
                    .coerceAtLeast(margin)
                val x = (anchorBounds.right - popupContentSize.width)
                    .coerceIn(margin, rightLimit)
                val below = anchorBounds.bottom + margin
                val y = if (below + popupContentSize.height <= windowSize.height) {
                    below
                } else {
                    (anchorBounds.top - popupContentSize.height - margin).coerceAtLeast(margin)
                }
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = LeafRadius.Card,
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 8.dp,
            // 固定宽度：Popup 内的 fillMaxWidth 会撑到整屏，菜单必须自持尺寸
            modifier = Modifier.width(168.dp),
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (favorite) R.string.action_unfavorite else R.string.action_favorite,
                            ),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    onClick = onToggleFavorite,
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    onClick = onDelete,
                )
            }
        }
    }
}

/** 列表容器间距：原型行与行之间留 9dp 灰缝，首行与分组标题之间留 12dp。 */
object LeafListMetrics {
    val RowGap = 9.dp
    val BeforeFirstRow = 12.dp
}

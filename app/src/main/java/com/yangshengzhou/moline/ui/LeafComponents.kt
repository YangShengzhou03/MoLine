package com.yangshengzhou.moline.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import com.yangshengzhou.moline.ui.theme.LeafAlpha
import com.yangshengzhou.moline.ui.theme.LeafRadius

/** 收藏星标的通用黄色（主流收藏交互惯例，仅用于已收藏的实心星图标）。 */
val LeafStarYellow = Color(0xFFFFC107)

/**
 * 顶部操作栏（ADR-026）：高 48dp（紧凑统一），标题 titleMedium 居中、三者各自垂直居中。
 * 默认白底栏（查看页用）；flat=true 时融入灰底画布（收藏/计算/子页等用）。
 */
@Composable
fun LeafTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigation: (@Composable () -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    flat: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(
        color = if (flat) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            // 标题水平居中：测量宽度约束在「栏宽 - 左右按钮 - 间隙」内，
            // 避免全宽内容（如搜索胶囊）与返回/操作按钮重叠
            SubcomposeLayout(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            ) { constraints ->
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val navPlaceable = navigation?.let { nav ->
                    subcompose("navigation") { nav() }.first().measure(loose)
                }
                val actionsPlaceable = subcompose("actions") {
                    Row(verticalAlignment = Alignment.CenterVertically) { actions() }
                }.first().measure(loose)
                val sideGap = 8.dp.roundToPx()
                val titleMaxWidth = (
                    constraints.maxWidth -
                        (navPlaceable?.width ?: 0) - actionsPlaceable.width - sideGap * 2
                    ).coerceAtLeast(0)
                val titlePlaceable = subcompose("title") {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (titleContent != null) {
                            titleContent()
                        } else {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }.first().measure(loose.copy(maxWidth = titleMaxWidth))
                val barHeight = maxOf(
                    48.dp.roundToPx(),
                    titlePlaceable.height,
                    navPlaceable?.height ?: 0,
                    actionsPlaceable.height,
                )
                layout(constraints.maxWidth, barHeight) {
                    // 三者各自在栏内垂直居中：若共用标题的 y 值，
                    // 48dp 按钮会相对 28dp 标题整体下沉约 10dp（顶栏对齐缺陷）
                    navPlaceable?.place(4.dp.roundToPx(), (barHeight - navPlaceable.height) / 2)
                    actionsPlaceable.place(
                        constraints.maxWidth - 4.dp.roundToPx() - actionsPlaceable.width,
                        (barHeight - actionsPlaceable.height) / 2,
                    )
                    // 全宽自定义内容（搜索胶囊等）紧贴返回钮右侧排布：整栏居中在
                    // 单侧无按钮时会与返回钮重叠（搜索页顶栏堆叠缺陷）；纯文字标题仍整栏居中
                    val titleX = if (titleContent != null) {
                        4.dp.roundToPx() + (navPlaceable?.width ?: 0) + sideGap
                    } else {
                        (constraints.maxWidth - titlePlaceable.width) / 2
                    }
                    titlePlaceable.place(titleX, (barHeight - titlePlaceable.height) / 2)
                }
            }
            // 分隔线仅在白底栏（查看页等浮于画布之上的场景）保留；
            // flat 模式融入灰底画布，再画线就是多余的视觉噪音
            if (!flat) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Hairline)),
                )
            }
        }
    }
}

/** 分组卡片：白底 12dp 圆角容器，承载列表项或表单内容。 */
@Composable
fun LeafGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = LeafRadius.Card,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(content = content)
    }
}

internal fun formatOf(name: String): String = when {
    name.endsWith(".dwg", ignoreCase = true) -> "DWG"
    name.endsWith(".dxf", ignoreCase = true) -> "DXF"
    name.endsWith(".plt", ignoreCase = true) || name.endsWith(".hpgl", ignoreCase = true) ||
        name.endsWith(".hpg", ignoreCase = true) || name.endsWith(".prn", ignoreCase = true) -> "PLT"
    name.endsWith(".nc", ignoreCase = true) || name.endsWith(".cnc", ignoreCase = true) ||
        name.endsWith(".gcode", ignoreCase = true) || name.endsWith(".tap", ignoreCase = true) -> "NC"
    name.endsWith(".heic", ignoreCase = true) || name.endsWith(".heif", ignoreCase = true) -> "HEIC"
    name.endsWith(".avif", ignoreCase = true) -> "AVIF"
    name.endsWith(".png", ignoreCase = true) -> "PNG"
    name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true) -> "JPG"
    name.endsWith(".bmp", ignoreCase = true) -> "BMP"
    name.endsWith(".webp", ignoreCase = true) -> "WEBP"
    name.endsWith(".gif", ignoreCase = true) -> "GIF"
    name.endsWith(".pdf", ignoreCase = true) -> "PDF"
    name.endsWith(".zip", ignoreCase = true) || name.endsWith(".jar", ignoreCase = true) ||
        name.endsWith(".kmz", ignoreCase = true) -> "ZIP"
    name.endsWith(".csv", ignoreCase = true) || name.endsWith(".xyz", ignoreCase = true) ||
        name.endsWith(".pts", ignoreCase = true) -> "PTS"
    else -> "FILE"
}

/** 细分隔线，用于卡片组内行与行之间。 */
@Composable
fun LeafRowDivider(modifier: Modifier = Modifier, startIndent: Int = 16) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Hairline)),
    )
}

/** 品牌蓝浅底圆形图标容器：列表入口、空态等复用。 */
@Composable
fun LeafTintedIconCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    circleSize: Int = 36,
    iconSize: Int = 18,
) {
    Box(
        modifier = modifier
            .size(circleSize.dp)
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(iconSize.dp),
        )
    }
}

/**
 * 瀑布流文件卡片（主流瀑布流风格）：上部灰底「封面」区（缩略图或浅蓝图标 + 左下格式角标），
 * 下部白底标题与时间行。单一 Surface 容器（12dp 圆角 + 细描边），按压有轻微缩放反馈。
 * 双列网格使用。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LeafFileCard(
    fileName: String,
    timeText: String,
    modifier: Modifier = Modifier,
    thumbnail: (@Composable () -> Unit)? = null,
    onClick: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    /** 多选模式：封面右上角显示复选标记。 */
    selectionMode: Boolean = false,
    /** 多选模式下的选中态（仅 selectionMode 时生效）。 */
    selected: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cardPress",
    )
    Surface(
        shape = LeafRadius.Card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Hairline)),
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick?.let { callback ->
                    {
                        // 长按操作菜单前的触觉确认（主流交互）
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        callback()
                    }
                },
            ),
    ) {
        Column {
            // 封面区：真实图纸缩略图（可选）+ 左下格式角标
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.25f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (thumbnail != null) {
                    thumbnail()
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        // 浅蓝圆形底 + 文档图标，比裸图标更精致
                        LeafTintedIconCircle(
                            icon = Icons.Rounded.Description,
                            circleSize = 56,
                            iconSize = 28,
                        )
                    }
                }
                Surface(
                    shape = LeafRadius.Capsule,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = formatOf(fileName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
                if (selectionMode) {
                    // 多选复选标记：右上角圆形，选中为品牌蓝底对勾，未选中为描边空圈
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .then(
                                if (selected) {
                                    Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                                } else {
                                    Modifier.border(
                                        1.5.dp,
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                        CircleShape,
                                    )
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
            // 信息区：标题两行 + 时间
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

package com.yangshengzhou.moline.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.ui.theme.LeafAlpha

/** 底栏内容区高度（不含手势条安全区）：图标 23dp + 间隙 3dp + 文字一行。 */
private val LeafBarHeight = 62.dp

/** 三栏主结构（ADR-030）：文件 / 工具箱 / 我的。 */
private val tabs = listOf(LeafPage.HOME, LeafPage.CALC, LeafPage.ME)

/** 页签图标统一取自 Material Icons（Rounded），与全站图标库一致。 */
private fun iconFor(page: LeafPage): ImageVector = when (page) {
    LeafPage.HOME -> Icons.Rounded.FolderOpen
    LeafPage.CALC -> Icons.Rounded.Construction
    else -> Icons.Rounded.Person
}

/**
 * 底栏：文件 / 工具箱 / 我的。
 *
 * 图标 + 文字两行式（图标在上、文字在下），选中项用品牌青 + 轻微放大，
 * 未选中为中性灰；白底 + 顶部 1dp 细线，三个页签等宽。
 */
@Composable
fun LeafBottomBar(
    selected: LeafPage,
    onSelect: (LeafPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(LeafBarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { page ->
                LeafBarItem(
                    icon = iconFor(page),
                    labelRes = page.labelRes,
                    // 收藏是「我」的子页，底栏归属「我」（否则该页无任何高亮）
                    active = selected == page ||
                        (selected == LeafPage.FAVORITE && page == LeafPage.ME),
                    onClick = { onSelect(page) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun LeafBarItem(
    icon: ImageVector,
    labelRes: Int,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "tab-tint",
    )
    val scale by animateFloatAsState(
        targetValue = if (active) 1.06f else 1f,
        label = "tab-icon-scale",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .semantics { selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier
                    .size(23.dp)
                    .scale(scale),
            )
            Text(
                text = stringResource(labelRes),
                color = color,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

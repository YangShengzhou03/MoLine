package com.yangshengzhou.moline.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.theme.LeafAlpha

private val LeafBarHeight = 56.dp

/** 新建钮：56dp 圆形品牌蓝浮动钮，上半凸出底栏，对标主流 App 中央动作键。 */
private val AddButtonSize = 56.dp

/** 圆钮凸出底栏顶线的距离。 */
private val AddButtonOverhang = 14.dp

/**
 * 底栏：首页 / 收藏 / 新建 / 计算 / 我。
 * 页签为纯文字样式（ADR-027，用户偏好）：选中品牌蓝加粗，未选中灰字；
 * 中间「新建」为 56dp 圆形品牌蓝加号动作钮，凸出底栏顶线悬浮（ADR-028）。
 * 顶部 1dp 分隔线，纯色无渐变。
 */
@Composable
fun LeafBottomBar(
    selected: LeafPage,
    onSelect: (LeafPage) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .navigationBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Hairline)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(LeafBarHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LeafBarItem(
                    page = LeafPage.HOME,
                    active = selected == LeafPage.HOME,
                    onClick = { onSelect(LeafPage.HOME) },
                    modifier = Modifier.weight(1f),
                )
                LeafBarItem(
                    page = LeafPage.FAVORITE,
                    active = selected == LeafPage.FAVORITE,
                    onClick = { onSelect(LeafPage.FAVORITE) },
                    modifier = Modifier.weight(1f),
                )
                // 中央留空槽位，凸出圆钮叠加在此处上方
                Spacer(modifier = Modifier.weight(1f))
                LeafBarItem(
                    page = LeafPage.CALC,
                    active = selected == LeafPage.CALC,
                    onClick = { onSelect(LeafPage.CALC) },
                    modifier = Modifier.weight(1f),
                )
                LeafBarItem(
                    page = LeafPage.ME,
                    active = selected == LeafPage.ME,
                    onClick = { onSelect(LeafPage.ME) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        AddButton(
            onClick = onAdd,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = -AddButtonOverhang),
        )
    }
}

@Composable
private fun LeafBarItem(
    page: LeafPage,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Inactive)
        },
        label = "tabTextColor",
    )
    // 去掉 Material 默认 ripple 边界突兀感，改用整体点击区域
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics { selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(page.labelRes),
            color = color,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/**
 * 中间「新建」动作钮：56dp 圆形（ADR-022 特例允许），品牌蓝填充 + 白色加号，
 * 凸出底栏顶线悬浮；外圈描底栏同色环，与分隔线和页面内容干净分离。
 */
@Composable
private fun AddButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        border = BorderStroke(3.dp, MaterialTheme.colorScheme.surface),
        modifier = modifier.size(AddButtonSize),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.tab_draw),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

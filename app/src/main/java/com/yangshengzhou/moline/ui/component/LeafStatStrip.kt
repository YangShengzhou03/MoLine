package com.yangshengzhou.moline.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType

/** 统计条的一项：数值 + 说明，整格可点（点「我的图纸」直达文件列表）。 */
data class LeafStat(val value: String, val label: String)

/**
 * 三格统计（原型「我的」页第三块）：三块白底圆角砖等分排列，砖间用统一网格间距；
 * 圆角与其它卡片一致（LeafRadius.Card），保持全站容器观感统一。
 */
@Composable
fun LeafStatStrip(
    stats: List<LeafStat>,
    modifier: Modifier = Modifier,
    onStatClick: (Int) -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LeafSpacing.ScreenH)
            .height(LeafSizes.StatH),
        horizontalArrangement = Arrangement.spacedBy(LeafSpacing.GridGutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stats.forEachIndexed { index, stat ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(LeafRadius.Card)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onStatClick(index) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stat.value,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stat.label,
                        style = LeafType.Desc,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

package com.yangshengzhou.moline.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.ui.theme.LeafRadius

/**
 * 三色快捷卡：整块渐变 + 半透明白色图标底板 + 白色标签。
 * 高度、圆角统一，三张卡等宽等高、顶对齐。
 */
@Composable
fun LeafQuickCard(
    icon: ImageVector,
    label: String,
    gradient: Brush,
    modifier: Modifier = Modifier,
    vip: Boolean = false,
    vipLabel: String = "VIP",
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(LeafRadius.Panel)
            .background(gradient)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.24f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text(text = label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        if (vip) {
            LeafVipBadge(text = vipLabel, modifier = Modifier.align(Alignment.TopEnd))
        }
    }
}

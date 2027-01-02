package com.yangshengzhou.moline.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yangshengzhou.moline.ui.theme.LeafColors
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType

/**
 * 会员金卡（原型「我的」页第二块）：香槟金渐变底 + 深棕角标「立即开通 ›」
 * + 皇冠标题 + 一行权益说明 + 三档价格胶囊 + 右侧「3档权益一致」。
 */
@Composable
fun LeafMemberCard(
    title: String,
    subtitle: String,
    prices: List<String>,
    priceNote: String,
    corner: String,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LeafSpacing.ScreenH)
            .height(LeafSizes.MemberH)
            .clip(LeafRadius.Panel)
            .background(LeafColors.GoldGradient),
    ) {
        // 右下角的会员卡贴片：两层旋转的圆角矩形，模拟原型里的立体卡片
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 26.dp, y = 30.dp)
                .size(width = 150.dp, height = 96.dp)
                .rotate(-18f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.12f)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 40.dp, y = 52.dp)
                .size(width = 150.dp, height = 96.dp)
                .rotate(-18f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFFF3DDBB).copy(alpha = 0.85f), Color(0xFFFFF7E9).copy(alpha = 0.55f)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, top = 22.dp, bottom = 16.dp, end = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.WorkspacePremium,
                    contentDescription = null,
                    tint = Color(0xFFC79A52),
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = title,
                    color = LeafColors.GoldInk,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = LeafColors.GoldSub,
                style = LeafType.Desc,
            )
            Spacer(Modifier.weight(1f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                prices.forEach { price ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(text = price, color = LeafColors.GoldInk, style = LeafType.Badge)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(text = priceNote, color = LeafColors.GoldSub, style = LeafType.Badge)
            }
        }
        LeafMemberCorner(text = corner, modifier = Modifier.align(Alignment.TopEnd), onClick = onOpen)
    }
}


package com.yangshengzhou.moline.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.theme.LeafColors
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 首页 VIP 横幅（原型首屏最大的一块）：
 * 蓝紫渐变底 + 深蓝 CADVIP 徽标 + 两行主副标题 + 底部奶油色试用飘带。
 * 右侧的立体插画用矢量画出蓝图板，避免引入位图。
 */
@Composable
fun LeafVipBanner(
    badge: String,
    headline: String,
    subtitle: String,
    ribbon: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LeafSpacing.ScreenH)
            .height(LeafSizes.BannerH)
            .clip(LeafRadius.Panel)
            .background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    0f to Color(0xFF6FA3E4),
                    0.45f to Color(0xFFB7D4F6),
                    1f to Color(0xFFEAF4FE),
                ),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        // 右侧立体插画（与原型同构：蓝色工作台 + 悬浮 UI 卡 + 图纸）
        Image(
            painter = painterResource(R.drawable.vip_banner_art),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 14.dp, y = 10.dp)
                .fillMaxHeight()
                .aspectRatio(400f / 420f, matchHeightConstraintsFirst = true)
                .alpha(0.96f),
        )
        // 左列：徽标 → 主标题 → 副标题 → 弹性留白 → 试用飘带；固定高度内绝不互相重叠
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxHeight()
                .padding(start = 16.dp, top = 13.dp, bottom = 13.dp, end = 70.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF16294F))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = badge,
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = headline,
                color = Color(0xFF162954),
                fontSize = 24.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                color = Color(0xFF1D3969),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFF5C95E))
                    .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CardGiftcard,
                    contentDescription = null,
                    tint = LeafColors.GoldInk,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = ribbon,
                    color = LeafColors.GoldInk,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 金色 VIP 角标：快捷卡、效率工具行右上角都用它。 */
@Composable
fun LeafVipBadge(modifier: Modifier = Modifier, text: String = "VIP") {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 0.dp, topEnd = 8.dp, bottomStart = 8.dp, bottomEnd = 0.dp))
            .background(LeafColors.AmberGradient)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.WorkspacePremium,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** 会员角标（深棕底白字）：会员金卡右上角的「立即开通 ›」。 */
@Composable
fun LeafMemberCorner(text: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(topEnd = 14.dp, bottomStart = 10.dp))
            .background(LeafColors.GoldInk)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}


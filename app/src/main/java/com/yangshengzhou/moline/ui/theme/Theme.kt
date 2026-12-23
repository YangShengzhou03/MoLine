package com.yangshengzhou.moline.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 品牌色体系：单一墨黑 #1F2329（与启动页同源，「以墨为线，以屏为纸」），仅与白色构成两色配色。
// 浅色主题主色 = 墨黑 #1F2329（白字对比约 15:1）；深色主题主色反相为「亮墨」近白 #E6E9ED，
// onPrimary 用墨黑，保持黑白反转后的墨色美学且深底可读（原蓝黑双档 #2E5480/#5F86AE 已废弃）。
private val BrandInk = Color(0xFF1F2329)
private val BrandInkLight = Color(0xFFE6E9ED)
private val White = Color(0xFFFFFFFF)
private val NearBlack = Color(0xFF1F2329)
private val LightGray = Color(0xFFF5F6F8)
private val SilverGray = Color(0xFFE5E7E9)

/** 分隔线/描边/未选中文字透明度：全局统一，避免各页混用。 */
object LeafAlpha {
    const val Hairline = 0.06f
    const val Strong = 0.12f
    const val Inactive = 0.55f
}

/**
 * 布局间距 token：页面左右边距、区块间距、卡片内边距、网格槽宽统一取值。
 * 各页面禁止再写魔法数字，保证相同元素在不同页面位置一致。
 */
object LeafSpacing {
    /** 页面左右安全边距 */
    val ScreenH = 16.dp

    /** 区块/分组之间的垂直间距 */
    val Section = 16.dp

    /** 卡片内部内边距 */
    val CardInner = 16.dp

    /** 页面内容底部留白 */
    val ContentBottom = 24.dp

    /** 双列网格槽宽 */
    val GridGutter = 12.dp
}

/**
 * 分层圆角体系（ADR-022，对标主流 App）：
 * 控件（按钮/输入框/筛选片）8dp、卡片 12dp、对话框 16dp、底部弹层顶部 20dp、搜索条胶囊。
 * 旧「全局 4dp 封顶」规范由 ADR-022 修订。
 */
object LeafRadius {
    /** 按钮、筛选片、输入框等控件 */
    val Control = RoundedCornerShape(8.dp)

    /** 卡片、分组容器 */
    val Card = RoundedCornerShape(12.dp)

    /** 对话框 */
    val Dialog = RoundedCornerShape(16.dp)

    /** 底部弹层：仅顶部圆角 */
    val Sheet = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

    /** 搜索条/徽标等胶囊形 */
    val Capsule = RoundedCornerShape(50)
}

private val LightColors = lightColorScheme(
    primary = BrandInk,
    onPrimary = White,
    // 灰底画布 + 白卡层次（主流 App 惯例）：页面底 #F5F6F8，卡片/顶栏/底栏纯白
    background = LightGray,
    onBackground = NearBlack,
    surface = White,
    onSurface = NearBlack,
    surfaceVariant = LightGray,
    onSurfaceVariant = NearBlack.copy(alpha = 0.62f),
    surfaceContainerLow = White,
    surfaceContainer = White,
    surfaceContainerHigh = LightGray,
    surfaceContainerHighest = SilverGray,
    error = Color(0xFFD32F2F),
    onError = White,
)

// 暗色方案：近黑画布 + 白色文字，容器一律不透明深灰、以明度递进区分层级（ADR-037）；
// 此前用白色低透明度递进，导致弹层/对话框/菜单在深色下呈半透明玻璃、透视下层内容。
private val DarkColors = darkColorScheme(
    primary = BrandInkLight,
    onPrimary = NearBlack,
    background = NearBlack,
    onBackground = White,
    surface = Color(0xFF252B33),
    onSurface = White,
    surfaceVariant = Color(0xFF2E343D),
    onSurfaceVariant = White.copy(alpha = 0.62f),
    surfaceContainerLow = Color(0xFF252B33),
    surfaceContainer = Color(0xFF2A3037),
    surfaceContainerHigh = Color(0xFF2F3640),
    surfaceContainerHighest = Color(0xFF39414C),
    error = Color(0xFFCF6679),
    onError = NearBlack,
)

/**
 * 形状：Material3 分层圆角。
 * small=控件 8dp、medium=卡片 12dp、large=对话框 16dp、extraLarge=弹层 20dp。
 */
private val leafShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/**
 * 排版层级（主流工具类 App 风格）：仅保留实际使用的层级，
 * 以字号与灰度区分信息层级，正文字号偏大保证可读性。
 */
private val leafTypography = Typography(
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun MolineTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = leafShapes,
        typography = leafTypography,
        content = content,
    )
}

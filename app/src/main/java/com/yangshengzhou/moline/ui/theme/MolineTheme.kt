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

// 品牌色体系：浅色为品牌青 #2E9B94 + 页面底 #F6F6F6 + 纯白卡片 + 近黑文字；
// 深色保留青作主色（提亮到 #5CB8B1 保证深底可读），画布为近黑。
private val Brand = LeafColors.Brand
private val BrandBright = LeafColors.BrandBright
private val White = LeafColors.Card
private val NearBlack = LeafColors.Ink
private val LightGray = LeafColors.PageBg
private val SilverGray = LeafColors.Hairline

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

    /** 搜索条/徽标等胶囊形 */
    val Capsule = RoundedCornerShape(50)

    /** 大面板：VIP 横幅、会员金卡、快捷卡等原型大块 */
    val Panel = RoundedCornerShape(14.dp)
}

/**
 * 尺寸 token：同一元素在不同页面取同一值，保证对齐一致。
 */
object LeafSizes {
    /** 搜索条 / 加号按钮高度。 */
    val SearchH = 44.dp

    /** 搜索框与下方的间距。 */
    val HeaderGap = 20.dp

    /** 文件行高度。 */
    val FileRowH = 78.dp

    /** 文件行缩略图边长。 */
    val Thumb = 56.dp

    /** 设置类菜单行高度。 */
    val LinkRowH = 60.dp

    /** 统计条高度。 */
    val StatH = 88.dp

    /** 头像圈边长。 */
    val Avatar = 40.dp

    /** 「我的」页大头像。 */
    val AvatarLg = 58.dp

    /** 首页 VIP 横幅高度。 */
    val BannerH = 138.dp

    /** 三色快捷卡高度。 */
    val QuickH = 112.dp

    /** 会员金卡高度。 */
    val MemberH = 146.dp
}

private val LightColors = lightColorScheme(
    primary = Brand,
    onPrimary = White,
    primaryContainer = LeafColors.BrandMist,
    onPrimaryContainer = LeafColors.BrandDeep,
    secondary = Brand,
    onSecondary = White,
    tertiary = LeafColors.Amber,
    // 灰底画布 + 白卡层次：页面底 #F6F6F6，卡片/顶栏/底栏纯白
    background = LightGray,
    onBackground = NearBlack,
    surface = White,
    onSurface = NearBlack,
    surfaceVariant = LeafColors.Fill,
    onSurfaceVariant = LeafColors.InkMuted,
    surfaceContainerLow = White,
    surfaceContainer = White,
    surfaceContainerHigh = LightGray,
    surfaceContainerHighest = SilverGray,
    outline = LeafColors.Hairline,
    outlineVariant = LeafColors.Hairline,
    error = LeafColors.Danger,
    onError = White,
)

// 暗色方案：近黑画布 + 白色文字，容器一律不透明深灰、以明度递进区分层级（ADR-037）；
// 此前用白色低透明度递进，导致弹层/对话框/菜单在深色下呈半透明玻璃、透视下层内容。
private val DarkColors = darkColorScheme(
    primary = BrandBright,
    onPrimary = NearBlack,
    primaryContainer = Color(0xFF1C3A38),
    onPrimaryContainer = Color(0xFFA9E6E1),
    secondary = Color(0xFF7FC8C3),
    onSecondary = NearBlack,
    tertiary = LeafColors.AmberLight,
    onTertiary = NearBlack,
    background = NearBlack,
    onBackground = White,
    surface = Color(0xFF252B33),
    onSurface = White,
    surfaceVariant = Color(0xFF2E343D),
    onSurfaceVariant = Color(0xFFA8B0BA),
    surfaceContainerLowest = Color(0xFF1D2228),
    surfaceContainerLow = Color(0xFF252B33),
    surfaceContainer = Color(0xFF2A3037),
    surfaceContainerHigh = Color(0xFF2F3640),
    surfaceContainerHighest = Color(0xFF39414C),
    outline = Color(0xFF454E5A),
    outlineVariant = Color(0xFF333B45),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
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
)

/**
 * 排版 token：三级层次（页面标题 / 分组标题 → 行标题 → 说明文字）。
 */
object LeafType {
    /** 页面主标题（「墨线 CAD」「工具箱」「我」）。 */
    val PageTitle = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)

    /** 页面副标题。 */
    val PageSubtitle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)

    /** 分组标题（「最近打开」「格式转换」「更多服务」）。 */
    val Section = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)

    /** 列表行标题（文件名、菜单项）。 */
    val RowTitle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)

    /** 说明 / 元信息。 */
    val Desc = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)

    /** 角标（DWG 等格式标记、价格胶囊）。 */
    val Badge = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
}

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


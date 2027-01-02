package com.yangshengzhou.moline.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 主题色板：品牌青 + 中性灰阶 + 蓝/琥珀两个功能辅助色，会员金卡独立色系。
 *
 * - 品牌青 `#2E9B94`：在白底上有 4.5:1 对比度，选中态、主按钮、可点文字均可直接使用
 * - 渐变仅保留「同色系轻微明度差」的克制品（快捷卡、金卡、顶部水汽），不做多段花哨渐变
 * - 圆角层级见 [LeafRadius]：控件 8 / 卡片 12 / 大面板 14 / 对话框 16 / 底部弹层 20
 *
 * 页面只允许引用这里的常量或 MaterialTheme 语义色，禁止再写裸 `Color(0x...)`。
 */
object LeafColors {

    // ---- 品牌 ----

    /** 品牌青：主色，选中态、可点文字、角标文字。 */
    val Brand = Color(0xFF2E9B94)

    /** 品牌青深调：按下态。 */
    val BrandDeep = Color(0xFF1F7F79)

    /** 品牌青亮调：头像圈、深色主题主色。 */
    val BrandBright = Color(0xFF5CB8B1)

    /** 品牌极浅：格式角标底、图标底板。 */
    val BrandMist = Color(0xFFE9F5F3)

    // ---- 中性 ----

    /** 页面底色。 */
    val PageBg = Color(0xFFF4F5F7)

    /** 卡片 / 弹层 / 顶栏 / 底栏底色。 */
    val Card = Color(0xFFFFFFFF)

    /** 主文字（标题、文件名）。 */
    val Ink = Color(0xFF141414)

    /** 说明文字 / 元信息。 */
    val InkMuted = Color(0xFF8A8A8A)

    /** 分隔线 / 极浅描边。 */
    val Hairline = Color(0xFFECEEF0)

    /** 缩略图底：无论主题明暗都保持纯黑（出图纯黑底，与位图无缝）。 */
    val ThumbBg = Color(0xFF000000)

    /** 浅底填充（输入框、未选中胶囊）。 */
    val Fill = Color(0xFFF1F2F4)

    // ---- 辅助色 ----

    /** 天蓝：看图快捷卡 / 图片转换。 */
    val Sky = Color(0xFF3F86EE)

    /** 天蓝浅调：快捷卡渐变尾。 */
    val SkySoft = Color(0xFF6FB3F2)

    /** 琥珀：转换快捷卡。 */
    val Amber = Color(0xFFEDA840)

    /** 琥珀浅调：渐变尾、价格气泡。 */
    val AmberLight = Color(0xFFF8C963)

    /** 会员金卡文字（深棕）。 */
    val GoldInk = Color(0xFF4A2E14)

    /** 会员金卡次级文字。 */
    val GoldSub = Color(0xFF6B4C2C)

    /** 语义警示色。 */
    val Danger = Color(0xFFD93A3A)

    // ---- 渐变（克制：同色系轻微明度差） ----

    /** 薄荷快捷卡：AI助手。 */
    val MintGradient = Brush.verticalGradient(listOf(Color(0xFF35A19A), Color(0xFF44B0A9)))

    /** 天蓝快捷卡：看图。 */
    val SkyGradient = Brush.verticalGradient(listOf(Sky, SkySoft))

    /** 琥珀快捷卡：转换。 */
    val AmberGradient = Brush.verticalGradient(listOf(Amber, AmberLight))

    /** 会员金卡：香槟金两段。 */
    val GoldGradient = Brush.linearGradient(listOf(Color(0xFFE6C4A2), Color(0xFFF6EADB)))

    /**
     * 页面顶部水汽：浅色为薄荷 → 页面底，深色为略亮冷灰 → 背景。
     * 取色跟随 [MaterialTheme]，避免深色主题下出现「亮渐变 + 暗卡片」的割裂。
     */
    @Composable
    fun topMist(): Brush {
        val base = MaterialTheme.colorScheme.background
        val top = if (base.luminance() < 0.5f) Color(0xFF1D232A) else Color(0xFFEFF6F5)
        return Brush.verticalGradient(0f to top, 1f to base)
    }
}

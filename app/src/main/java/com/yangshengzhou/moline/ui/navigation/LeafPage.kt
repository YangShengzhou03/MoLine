package com.yangshengzhou.moline.ui.navigation

import androidx.annotation.StringRes
import com.yangshengzhou.moline.R

/**
 * 全部页面态（ADR-024，ADR-025 增补 SPLASH）：单一枚举驱动导航。
 * SEARCH / VIEWER 为覆盖页（隐藏底栏）；SPLASH 为冷启动启动页（隐藏底栏）。
 */
enum class LeafPage(@StringRes val labelRes: Int) {
    SPLASH(R.string.app_name),
    HOME(R.string.tab_home),
    FAVORITE(R.string.tab_favorite),
    CALC(R.string.tab_calc),
    ME(R.string.tab_me),
    SEARCH(R.string.action_search),
    VIEWER(R.string.app_name),
    /** 栅格查看（位图 / PDF）：独立于矢量管线，隐藏底栏。 */
    RASTER(R.string.tab_raster),
    /** 压缩包浏览：列出内部可打开文件，隐藏底栏。 */
    ARCHIVE(R.string.tab_archive),
    // ---- 计算工具箱子页：由计算入口进入，均为覆盖页（隐藏底栏） ----
    CALC_EXPR(R.string.calc_expr),
    CALC_SCALE(R.string.calc_scale),
    CALC_CONVERT(R.string.calc_convert),
    CALC_DMS(R.string.calc_dms),
    CALC_ENGINEER(R.string.calc_engineer),
    CALC_GEO(R.string.calc_geo),
}

/** 是否为覆盖页：覆盖页隐藏底部导航栏。 */
val LeafPage.isOverlay: Boolean
    get() = this == LeafPage.SEARCH || this == LeafPage.VIEWER ||
        this == LeafPage.RASTER || this == LeafPage.ARCHIVE ||
        this == LeafPage.CALC_EXPR || this == LeafPage.CALC_SCALE ||
        this == LeafPage.CALC_CONVERT || this == LeafPage.CALC_DMS ||
        this == LeafPage.CALC_ENGINEER || this == LeafPage.CALC_GEO

/** 是否隐藏底栏：覆盖页与启动页均不显示底栏。 */
val LeafPage.showBottomBar: Boolean
    get() = this != LeafPage.SPLASH && !isOverlay

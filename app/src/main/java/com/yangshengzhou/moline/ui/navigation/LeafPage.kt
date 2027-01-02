package com.yangshengzhou.moline.ui.navigation

import androidx.annotation.StringRes
import com.yangshengzhou.moline.R

/**
 * 全部页面态（ADR-024，ADR-025 增补 SPLASH）：单一枚举驱动导航。
 * SEARCH / VIEWER 为覆盖页（隐藏底栏）；SPLASH 为冷启动启动页（隐藏底栏）。
 */
enum class LeafPage(@StringRes val labelRes: Int) {
    SPLASH(R.string.app_name),
    /** 三栏之一：文件（主页、最近打开、批量操作）。 */
    HOME(R.string.tab_files),
    /** 二级页：收藏（由「我」页进入）。 */
    FAVORITE(R.string.tab_favorite),
    /** 三栏之一：工具箱（工程计算六件套 + 图纸转换）。 */
    CALC(R.string.tab_tools),
    /** 三栏之一：我的（本机图纸统计、设置、帮助与反馈）。 */
    ME(R.string.tab_me),
    /** 二级页：设置（单位、线宽、字体、主题、授权）。 */
    SETTINGS(R.string.me_settings),
    /** 二级页：常见问题。 */
    HELP(R.string.me_menu_faq),
    /** 二级页：帮助与反馈。 */
    FEEDBACK(R.string.me_help),
    /** 二级页：会员中心（权益清单 + 三档套餐）。 */
    MEMBER(R.string.me_menu_member),
    /** 二级页：权益说明。 */
    RIGHTS(R.string.me_menu_rights),
    /** 二级页：我的订单。 */
    ORDERS(R.string.me_menu_orders),
    /** 覆盖页：登录（本机账号）。 */
    LOGIN(R.string.login_title),
    SEARCH(R.string.action_search),
    VIEWER(R.string.app_name),
    /** DWG 查看：ODA 内核渲染，隐藏底栏。 */
    ODA(R.string.viewer_oda),
    /** 栅格查看（位图 / PDF）：独立于矢量管线，隐藏底栏。 */
    RASTER(R.string.tab_raster),
    /** 压缩包浏览：列出内部可打开文件，隐藏底栏。 */
    ARCHIVE(R.string.tab_archive),
    // ---- 计算工具箱子页：由工具箱入口进入，均为覆盖页（隐藏底栏） ----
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
        this == LeafPage.ODA ||
        this == LeafPage.RASTER || this == LeafPage.ARCHIVE ||
        this == LeafPage.SETTINGS || this == LeafPage.HELP || this == LeafPage.FEEDBACK ||
        this == LeafPage.MEMBER || this == LeafPage.RIGHTS || this == LeafPage.ORDERS ||
        this == LeafPage.LOGIN ||
        this == LeafPage.CALC_EXPR || this == LeafPage.CALC_SCALE ||
        this == LeafPage.CALC_CONVERT || this == LeafPage.CALC_DMS ||
        this == LeafPage.CALC_ENGINEER || this == LeafPage.CALC_GEO

/** 是否隐藏底栏：覆盖页与启动页均不显示底栏。 */
val LeafPage.showBottomBar: Boolean
    get() = this != LeafPage.SPLASH && !isOverlay

/**
 * 底栏一级页：进入时清空导航栈。
 * 其余页面（含收藏这类"底栏页的子页"）入栈，保证返回键有处可去。
 */
val LeafPage.isTabRoot: Boolean
    get() = this == LeafPage.HOME || this == LeafPage.CALC || this == LeafPage.ME

/** 计算工具箱子页：共用同一个承载页 CalcToolPage，只有标题不同。 */
val LeafPage.isCalcTool: Boolean
    get() = when (this) {
        LeafPage.CALC_EXPR, LeafPage.CALC_SCALE, LeafPage.CALC_CONVERT,
        LeafPage.CALC_DMS, LeafPage.CALC_ENGINEER, LeafPage.CALC_GEO,
        -> true
        else -> false
    }

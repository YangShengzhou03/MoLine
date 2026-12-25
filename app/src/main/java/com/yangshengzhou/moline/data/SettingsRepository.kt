package com.yangshengzhou.moline.data

import android.content.Context
import android.content.res.Resources
import com.yangshengzhou.moline.engine.MeasureUnit
import java.util.Locale

/** 应用主题模式。 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** 应用语言模式：跟随系统 / 强制中文 / 强制英文。 */
enum class LanguageMode { SYSTEM, CHINESE, ENGLISH }

/** 语言对应的 Locale；跟随系统时取系统当前语言。 */
val LanguageMode.locale: Locale
    get() = when (this) {
        LanguageMode.CHINESE -> Locale.SIMPLIFIED_CHINESE
        LanguageMode.ENGLISH -> Locale.ENGLISH
        LanguageMode.SYSTEM -> Resources.getSystem().configuration.locales[0]
    }

/** 设置持久化（ADR-015 / ADR-027）：测量、导出、外观、查看器、通用。 */
class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("leafcad_settings", Context.MODE_PRIVATE)

    var measureUnit: MeasureUnit
        get() = MeasureUnit.fromName(prefs.getString(KEY_UNIT, null))
        set(value) {
            prefs.edit().putString(KEY_UNIT, value.name).apply()
        }

    var exportFactor: Int
        get() = prefs.getInt(KEY_FACTOR, DEFAULT_FACTOR).coerceIn(1, 3)
        set(value) {
            prefs.edit().putInt(KEY_FACTOR, value.coerceIn(1, 3)).apply()
        }

    /** 主题模式：跟随系统 / 强制浅色 / 强制深色。 */
    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "") }
            .getOrDefault(ThemeMode.SYSTEM)
        set(value) {
            prefs.edit().putString(KEY_THEME, value.name).apply()
        }

    /** 语言：跟随系统 / 中文 / English。切换后需重建 Activity 生效。 */
    var language: LanguageMode
        get() = runCatching { LanguageMode.valueOf(prefs.getString(KEY_LANGUAGE, null) ?: "") }
            .getOrDefault(LanguageMode.SYSTEM)
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
        }

    /** 查看图纸时保持屏幕常亮。 */
    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ON, false)
        set(value) {
            prefs.edit().putBoolean(KEY_KEEP_ON, value).apply()
        }

    /** 深色画布网格显示开关（ADR-048 网格的可视开关）。 */
    var showGrid: Boolean
        get() = prefs.getBoolean(KEY_SHOW_GRID, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_GRID, value).apply()
        }

    /** 线宽渲染：true 按图纸线宽粗细，false 统一细线。 */
    var lineWidths: Boolean
        get() = prefs.getBoolean(KEY_LINE_WIDTHS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_LINE_WIDTHS, value).apply()
        }

    /** 文字显示倍率档位：1 标准 / 2 大 / 3 特大（渲染时映射为 1x/1.4x/1.8x）。 */
    var textScale: Int
        get() = prefs.getInt(KEY_TEXT_SCALE, 1).coerceIn(1, 3)
        set(value) {
            prefs.edit().putInt(KEY_TEXT_SCALE, value.coerceIn(1, 3)).apply()
        }

    /** 测量结果小数位数：0 / 1 / 2（默认 2）。 */
    var measureDecimals: Int
        get() = prefs.getInt(KEY_MEASURE_DECIMALS, 2).coerceIn(0, 2)
        set(value) {
            prefs.edit().putInt(KEY_MEASURE_DECIMALS, value.coerceIn(0, 2)).apply()
        }

    /**
     * 字体替换映射：原始字体文件名（大写，如 ROMANS.SHX）→ 目标（系统字族名或已导入字体文件名）。
     * 以「源\\t目标」逐行存储；值来自设置页选择。
     */
    var fontMap: Map<String, String>
        get() = (prefs.getString(KEY_FONT_MAP, null) ?: "")
            .split('\n')
            .filter { it.contains('\t') }
            .associate { line ->
                val i = line.indexOf('\t')
                line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim()
            }
            .filterKeys { it.isNotEmpty() }
            .filterValues { it.isNotEmpty() }
        set(value) {
            val raw = value.entries
                .joinToString("\n") { "${it.key}\t${it.value}" }
            prefs.edit().putString(KEY_FONT_MAP, raw).apply()
        }

    /** 对象捕捉开关：测量时吸附端点 / 中点 / 交点 / 圆心。 */
    var snapEnabled: Boolean
        get() = prefs.getBoolean(KEY_SNAP, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SNAP, value).apply()
        }

    /** 搜索历史：最近 10 条、最新在前（换行分隔保序，去重不区分大小写）。 */
    val searchHistory: List<String>
        get() = (prefs.getString(KEY_SEARCH_HISTORY, null) ?: "")
            .split('\n')
            .filter { it.isNotBlank() }

    /** 记录一次搜索关键词：去重置顶，超出 10 条截断。 */
    fun addSearchQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val updated = (listOf(q) + searchHistory.filterNot { it.equals(q, ignoreCase = true) }).take(10)
        prefs.edit().putString(KEY_SEARCH_HISTORY, updated.joinToString("\n")).apply()
    }

    /** 清空搜索历史。 */
    fun clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    /**
     * 上次查看位置（uri → [centerX, centerY, scale]）；未记录返回 null。
     * 真实场景：大图纸重新打开不必重新找位置，直接回到离开时的视图。
     */
    fun loadViewState(uri: String): FloatArray? {
        val raw = prefs.getString(KEY_VIEW_STATE_PREFIX + uri, null) ?: return null
        val p = raw.split(',').mapNotNull { it.toFloatOrNull() }
        return if (p.size == 3 && p[2] > 0f && p.all { it.isFinite() }) {
            floatArrayOf(p[0], p[1], p[2])
        } else {
            null
        }
    }

    /** 记录某图纸的查看位置（手势结束时调用，apply 异步写入开销可忽略）。 */
    fun saveViewState(uri: String, centerX: Float, centerY: Float, scale: Float) {
        if (!centerX.isFinite() || !centerY.isFinite() || !scale.isFinite() || scale <= 0f) return
        prefs.edit()
            .putString(KEY_VIEW_STATE_PREFIX + uri, "$centerX,$centerY,$scale")
            .apply()
    }

    /** 上次图层显隐状态（uri → 隐藏图层序号集合）；未记录返回空集合。 */
    fun loadLayerState(uri: String): Set<Int> {
        val raw = prefs.getString(KEY_LAYER_STATE_PREFIX + uri, null) ?: return emptySet()
        return raw.split(',').mapNotNull { it.toIntOrNull() }.toSet()
    }

    /** 记录某图纸的图层显隐状态（图层面板变化时调用）。 */
    fun saveLayerState(uri: String, hidden: Set<Int>) {
        if (hidden.isEmpty()) {
            prefs.edit().remove(KEY_LAYER_STATE_PREFIX + uri).apply()
        } else {
            prefs.edit().putString(KEY_LAYER_STATE_PREFIX + uri, hidden.joinToString(",")).apply()
        }
    }

    /** 删除图纸记录时同步清掉该图纸的视图/图层状态，避免 SharedPreferences 无限增长。 */
    fun clearDrawingState(uri: String) {
        prefs.edit()
            .remove(KEY_VIEW_STATE_PREFIX + uri)
            .remove(KEY_LAYER_STATE_PREFIX + uri)
            .apply()
    }

    /** 累计成功打开图纸次数（评分引导依据）。 */
    var openCount: Int
        get() = prefs.getInt(KEY_OPEN_COUNT, 0)
        set(value) {
            prefs.edit().putInt(KEY_OPEN_COUNT, value).apply()
        }

    /** 用户已选择「不再提醒」评分引导。 */
    var ratingDismissed: Boolean
        get() = prefs.getBoolean(KEY_RATING_DISMISSED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_RATING_DISMISSED, value).apply()
        }

    companion object {
        private const val KEY_UNIT = "measure_unit"
        private const val KEY_FACTOR = "export_factor"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LANGUAGE = "language_mode"
        private const val KEY_KEEP_ON = "keep_screen_on"
        private const val KEY_SHOW_GRID = "show_grid"
        private const val KEY_LINE_WIDTHS = "line_widths"
        private const val KEY_TEXT_SCALE = "text_scale"
        private const val KEY_MEASURE_DECIMALS = "measure_decimals"
        private const val KEY_SNAP = "snap_enabled"
        private const val KEY_FONT_MAP = "font_map"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_VIEW_STATE_PREFIX = "view_state_"
        private const val KEY_LAYER_STATE_PREFIX = "layer_state_"
        private const val KEY_OPEN_COUNT = "open_count"
        private const val KEY_RATING_DISMISSED = "rating_dismissed"
        private const val DEFAULT_FACTOR = 2
    }
}

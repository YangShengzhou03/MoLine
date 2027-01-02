package com.yangshengzhou.moline.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yangshengzhou.moline.data.SettingsRepository
import com.yangshengzhou.moline.engine.MeasureUnit

/**
 * 设置项的 Compose 镜像：内存里保存一份可观察状态，写入即落盘。
 *
 * 之前这些值散落在外壳里的十几个 `var xxx by remember`，每个都要「赋值 + 写仓库」两行。
 * 现在统一由这里托管，UI 只读写属性。
 */
@Stable
class LeafSettingsState(private val repo: SettingsRepository) {

    private var measureUnitState by mutableStateOf(repo.measureUnit)
    var measureUnit: MeasureUnit
        get() = measureUnitState
        set(value) {
            measureUnitState = value
            repo.measureUnit = value
        }

    private var exportFactorState by mutableIntStateOf(repo.exportFactor)
    var exportFactor: Int
        get() = exportFactorState
        set(value) {
            exportFactorState = value
            repo.exportFactor = value
        }

    private var showGridState by mutableStateOf(repo.showGrid)
    var showGrid: Boolean
        get() = showGridState
        set(value) {
            showGridState = value
            repo.showGrid = value
        }

    private var lineWidthsState by mutableStateOf(repo.lineWidths)
    var lineWidths: Boolean
        get() = lineWidthsState
        set(value) {
            lineWidthsState = value
            repo.lineWidths = value
        }

    private var textScaleState by mutableIntStateOf(repo.textScale)
    var textScale: Int
        get() = textScaleState
        set(value) {
            textScaleState = value
            repo.textScale = value
        }

    private var measureDecimalsState by mutableIntStateOf(repo.measureDecimals)
    var measureDecimals: Int
        get() = measureDecimalsState
        set(value) {
            measureDecimalsState = value
            repo.measureDecimals = value
        }

    /** 字体替换映射：源字体名（大写） → 目标字体文件。 */
    private var fontMapState by mutableStateOf(repo.fontMap)
    var fontMap: Map<String, String>
        get() = fontMapState
        set(value) {
            fontMapState = value
            repo.fontMap = value
        }

    /** 本机登录账号；空串表示未登录。 */
    var userName by mutableStateOf(repo.userName)
        private set

    fun signIn(name: String) {
        val trimmed = name.trim()
        userName = trimmed
        repo.userName = trimmed
    }

    fun signOut() {
        userName = ""
        repo.userName = ""
    }

    /** 搜索历史（列表页用，写入后立即刷新镜像）。 */
    var searchHistory by mutableStateOf(repo.searchHistory)
        private set

    fun addSearchQuery(query: String) {
        repo.addSearchQuery(query)
        searchHistory = repo.searchHistory
    }

    fun clearSearchHistory() {
        repo.clearSearchHistory()
        searchHistory = repo.searchHistory
    }

    /** 累计打开次数。 */
    var openCount by mutableIntStateOf(repo.openCount)
        private set

    fun countOpen() {
        repo.openCount = repo.openCount + 1
        openCount = repo.openCount
    }
}

@Composable
fun rememberLeafSettingsState(repo: SettingsRepository): LeafSettingsState =
    remember(repo) { LeafSettingsState(repo) }

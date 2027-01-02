package com.yangshengzhou.moline.ui.app

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.FileSupport
import com.yangshengzhou.moline.data.Thumbnails
import com.yangshengzhou.moline.ui.component.LeafSubPage
import com.yangshengzhou.moline.ui.component.buildFontResolver
import com.yangshengzhou.moline.ui.navigation.LeafPage
import com.yangshengzhou.moline.ui.screen.splash.SplashScreen
import com.yangshengzhou.moline.ui.screen.home.HomeScreen
import com.yangshengzhou.moline.ui.screen.home.SearchScreen
import com.yangshengzhou.moline.ui.screen.mine.FavoritesScreen
import com.yangshengzhou.moline.ui.screen.mine.FeedbackScreen
import com.yangshengzhou.moline.ui.screen.mine.HelpScreen
import com.yangshengzhou.moline.ui.screen.mine.LoginScreen
import com.yangshengzhou.moline.ui.screen.mine.MembershipScreen
import com.yangshengzhou.moline.ui.screen.mine.OrdersScreen
import com.yangshengzhou.moline.ui.screen.mine.ProfileScreen
import com.yangshengzhou.moline.ui.screen.mine.RightsScreen
import com.yangshengzhou.moline.ui.screen.mine.SettingsScreen
import com.yangshengzhou.moline.ui.screen.mine.SettingsSection
import com.yangshengzhou.moline.ui.screen.tools.CalcScreen
import com.yangshengzhou.moline.ui.screen.tools.CalcToolPage
import com.yangshengzhou.moline.ui.screen.viewer.ArchiveScreen
import com.yangshengzhou.moline.ui.screen.viewer.ModouViewerScreen
import com.yangshengzhou.moline.ui.screen.viewer.OdaViewerScreen
import com.yangshengzhou.moline.ui.screen.viewer.RasterViewerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 三栏一级页。 */
@Composable
internal fun TabPageHost(state: LeafAppState, page: LeafPage) {
    val nav = state.nav
    val document = state.document
    when (page) {
        LeafPage.HOME -> HomeScreen(
            records = state.records,
            client = state.parser,
            onOpen = { state.openFilePicker?.invoke() },
            onOpenSearch = { nav.go(LeafPage.SEARCH) },
            onOpenAll = { nav.go(LeafPage.SEARCH) },
            onOpenRecord = { document.open(Uri.parse(it.uri)) },
            // 删除只从最近打开记录里移除，不动磁盘上的原文件；无需二次确认
            onDeleteRecord = {
                state.repo.remove(it.uri)
                state.refreshRecords()
            },
            onToggleFavorite = {
                state.repo.setFavorite(it.uri, !it.favorite)
                state.refreshRecords()
            },
            onRefresh = { state.refreshRecordsFromDisk() },
            onOpenVip = { nav.go(LeafPage.ME) },
            // 「转换」快捷卡直达工具箱的转换区，而不是跳到我页
            onOpenTools = { nav.go(LeafPage.CALC) },
            onOpenAi = {
                Toast.makeText(state.context, R.string.toast_ai_pending, Toast.LENGTH_SHORT).show()
            },
        )

        LeafPage.FAVORITE -> FavoritesScreen(
            favorites = state.favorites,
            client = state.parser,
            onOpenFile = { state.openFilePicker?.invoke() },
            onOpen = { document.open(Uri.parse(it.uri)) },
            onUnfavorite = {
                state.repo.setFavorite(it.uri, false)
                state.refreshRecords()
            },
            onDeleteRecord = { state.repo.remove(it.uri); state.refreshRecords() },
        )

        LeafPage.CALC -> {
            val fontResolver = remember(state.fontStore, state.settings.fontMap) {
                buildFontResolver(state.fontStore, state.settings.fontMap)
            }
            CalcScreen(
                onOpen = { nav.go(it) },
                fontResolver = fontResolver,
                fallbackTypeface = state.fallbackTypeface,
            )
        }

        LeafPage.ME -> ProfileScreen(
            drawingCount = state.records.size,
            userName = state.settings.userName.takeIf { it.isNotBlank() },
            onLogin = { nav.go(LeafPage.LOGIN) },
            onLogout = { state.settings.signOut() },
            onMember = { nav.go(LeafPage.MEMBER) },
            onOrders = { nav.go(LeafPage.ORDERS) },
            onRights = { nav.go(LeafPage.RIGHTS) },
            onFaq = { nav.go(LeafPage.HELP) },
            onAi = {
                Toast.makeText(state.context, R.string.toast_ai_pending, Toast.LENGTH_SHORT).show()
            },
            onPrivacy = {
                state.settingsSection = SettingsSection.PRIVACY
                nav.go(LeafPage.SETTINGS)
            },
            onSettings = {
                state.settingsSection = null
                nav.go(LeafPage.SETTINGS)
            },
            onHelp = { nav.go(LeafPage.FEEDBACK) },
            onAbout = {
                state.settingsSection = SettingsSection.ABOUT
                nav.go(LeafPage.SETTINGS)
            },
            onDrawings = { nav.go(LeafPage.SEARCH) },
        )

        else -> Unit
    }
}

/** 覆盖页 / 二级页。 */
@Composable
internal fun OverlayPageHost(state: LeafAppState, hooks: LeafThemeHooks, page: LeafPage) {
    val nav = state.nav
    val document = state.document
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    when (page) {
        LeafPage.LOGIN -> LoginScreen(
            onLogin = { name ->
                state.settings.signIn(name)
                nav.back()
            },
            onBack = { nav.back() },
        )

        LeafPage.SEARCH -> SearchScreen(
            records = state.records,
            client = state.parser,
            history = state.settings.searchHistory,
            onBack = { nav.back() },
            onOpenRecord = { document.open(Uri.parse(it.uri)) },
            onOpenFile = { state.openFilePicker?.invoke() },
            onDeleteRecord = { state.repo.remove(it.uri); state.refreshRecords() },
            onToggleFavorite = { state.repo.setFavorite(it.uri, !it.favorite); state.refreshRecords() },
            onRecordQuery = { query -> state.settings.addSearchQuery(query) },
            onClearHistory = { state.settings.clearSearchHistory() },
        )

        LeafPage.VIEWER -> {
            val fontResolver = remember(state.fontStore, state.settings.fontMap) {
                buildFontResolver(state.fontStore, state.settings.fontMap)
            }
            ModouViewerScreen(
                model = document.model,
                loading = document.loading,
                openFailed = document.openFailed,
                name = document.name,
                isFavorite = state.isFavorite,
                onToggleFavorite = {
                    val uri = document.uri ?: return@ModouViewerScreen
                    state.repo.setFavorite(uri.toString(), !state.isFavorite)
                    state.refreshRecords()
                },
                onBack = { document.close() },
                onRetry = { document.retry() },
                fontResolver = fontResolver,
                fallbackTypeface = state.fallbackTypeface,
                showGrid = state.settings.showGrid,
                onShowGridChange = { state.settings.showGrid = it },
            )
        }

        LeafPage.ODA -> OdaViewerScreen(
            file = document.odaFile,
            name = document.name,
            isFavorite = state.isFavorite,
            onToggleFavorite = {
                val uri = document.uri ?: return@OdaViewerScreen
                state.repo.setFavorite(uri.toString(), !state.isFavorite)
                state.refreshRecords()
            },
            onBack = { document.closeOda() },
        )

        LeafPage.RASTER -> document.rasterFile?.let { file ->
            RasterViewerScreen(
                file = file,
                kind = document.rasterKind,
                name = document.name,
                onBack = { document.closeRaster() },
            )
        }

        LeafPage.ARCHIVE -> document.archiveFile?.let { file ->
            ArchiveScreen(
                file = file,
                onOpenEntry = { entry, entryName ->
                    document.closeArchive()
                    document.open(Uri.fromFile(entry), entryName)
                },
                onBack = { document.closeArchive() },
            )
        }

        LeafPage.SETTINGS -> SettingsScreen(
            measureUnit = state.settings.measureUnit,
            exportFactor = state.settings.exportFactor,
            themeMode = hooks.themeMode,
            keepScreenOn = hooks.keepScreenOn,
            languageMode = hooks.languageMode,
            thumbCacheSize = state.thumbCacheSize,
            showGrid = state.settings.showGrid,
            lineWidths = state.settings.lineWidths,
            textScale = state.settings.textScale,
            measureDecimals = state.settings.measureDecimals,
            fontStore = state.fontStore,
            fontMap = state.settings.fontMap,
            importedFonts = state.importedFonts,
            onUnitChange = { state.settings.measureUnit = it },
            onFactorChange = { state.settings.exportFactor = it },
            onThemeChange = hooks.onThemeChange,
            onLanguageChange = hooks.onLanguageChange,
            onShowGridChange = { state.settings.showGrid = it },
            onLineWidthsChange = { state.settings.lineWidths = it },
            onTextScaleChange = { state.settings.textScale = it },
            onMeasureDecimalsChange = { state.settings.measureDecimals = it },
            onFontMapChange = { state.settings.fontMap = it },
            onImportedFontsChange = { state.importedFonts = it },
            onKeepScreenOnChange = hooks.onKeepScreenOnChange,
            onClearThumbCache = {
                scope.launch {
                    state.thumbCacheSize = withContext(Dispatchers.IO) {
                        Thumbnails.clear(context)
                        Thumbnails.diskUsage(context)
                    }
                    Toast.makeText(context, R.string.thumbs_cleared, Toast.LENGTH_SHORT).show()
                }
            },
            recordCount = state.records.count { !it.favorite },
            onClearHistory = {
                val removed = state.records.filterNot { it.favorite }
                state.repo.clearHistory()
                scope.launch {
                    // 快照是磁盘 IO，记录多时同步删会卡住主线程
                    withContext(Dispatchers.IO) {
                        removed.forEach { FileSupport.deleteSnapshot(context, Uri.parse(it.uri)) }
                    }
                    state.refreshRecords()
                }
            },
            section = state.settingsSection,
            onSectionChange = { state.settingsSection = it },
            onBack = { nav.back() },
        )

        LeafPage.HELP -> LeafSubPage(title = stringResource(R.string.me_menu_faq), onBack = { nav.back() }) {
            HelpScreen()
        }

        LeafPage.FEEDBACK -> LeafSubPage(title = stringResource(R.string.me_help), onBack = { nav.back() }) {
            FeedbackScreen()
        }

        LeafPage.MEMBER -> MembershipScreen(onBack = { nav.back() })

        LeafPage.RIGHTS -> RightsScreen(onBack = { nav.back() })

        LeafPage.ORDERS -> OrdersScreen(onBack = { nav.back() })

        else -> Unit
    }
}

/** 计算工具箱子页：六个入口共用一个承载页。 */
@Composable
internal fun CalcToolRoute(state: LeafAppState, page: LeafPage) {
    CalcToolPage(page, state.settings.measureDecimals, onBack = { state.nav.back() })
}

@Composable
internal fun SplashRoute() {
    SplashScreen()
}

package com.yangshengzhou.moline.ui.app

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.yangshengzhou.moline.data.CrashLog
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.data.DrawingRepository
import com.yangshengzhou.moline.data.FontStore
import com.yangshengzhou.moline.data.LanguageMode
import com.yangshengzhou.moline.data.SampleDrawings
import com.yangshengzhou.moline.data.SettingsRepository
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.data.Thumbnails
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.navigation.LeafBottomBar
import com.yangshengzhou.moline.ui.navigation.LeafNavigator
import com.yangshengzhou.moline.ui.navigation.LeafPage
import com.yangshengzhou.moline.ui.navigation.isCalcTool
import com.yangshengzhou.moline.ui.navigation.rememberLeafNavigator
import com.yangshengzhou.moline.ui.navigation.showBottomBar
import com.yangshengzhou.moline.ui.screen.mine.SettingsSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 外部「打开方式」唤起时携带的图纸引用（stamp 让同一文件重复打开也能触发重新加载）。 */
data class ExternalRef(val uri: String, val stamp: Long = System.nanoTime())

/** 主题 / 语言 / 常亮：由 Activity 持有真实状态，外壳只读值 + 回调。 */
data class LeafThemeHooks(
    val themeMode: ThemeMode,
    val languageMode: LanguageMode,
    val keepScreenOn: Boolean,
    val onThemeChange: (ThemeMode) -> Unit,
    val onLanguageChange: (LanguageMode) -> Unit,
    val onKeepScreenOnChange: (Boolean) -> Unit,
)

/**
 * 外壳持有的可观察状态：记录表、字体清单、一次性对话框。
 *
 * 这些状态原来散在 `LeafApp` 函数体里，导致页面分支只能写成巨型 `when` 内联闭包。
 * 收进一个 @Stable 持有者后，各页面路由可以按需取用，外壳本身只剩"画什么"。
 */
@Stable
class LeafAppState(
    val context: Context,
    val repo: DrawingRepository,
    val parser: ParserClient,
    val settings: LeafSettingsState,
    val nav: LeafNavigator,
    val fontStore: FontStore,
    val document: LeafDocumentHost,
    private val recordsState: MutableState<List<DrawingRecord>>,
) {
    val records: List<DrawingRecord> get() = recordsState.value
    var importedFonts by mutableStateOf<List<String>>(emptyList())
    var fallbackTypeface by mutableStateOf<Typeface?>(null)
    var settingsSection by mutableStateOf<SettingsSection?>(null)
    var thumbCacheSize by mutableStateOf<Long?>(null)
    var crashLog by mutableStateOf<String?>(null)

    /** 打开系统文件选择器（由外壳注入，页面只调用）。 */
    var openFilePicker: (() -> Unit)? = null

    val favorites: List<DrawingRecord> get() = records.filter { it.favorite }

    val isFavorite: Boolean
        get() = document.uri?.let { uri -> favorites.any { it.uri == uri.toString() } } == true

    fun refreshRecords() {
        recordsState.value = repo.all()
    }

    /** 下拉刷新：重读记录表并校正文件体积（IO 线程），完成后更新界面。 */
    suspend fun refreshRecordsFromDisk() {
        recordsState.value = withContext(Dispatchers.IO) { repo.refresh() }
    }

    fun updateRecords(list: List<DrawingRecord>) {
        recordsState.value = list
    }
}

/**
 * 应用外壳：页面栈 + 页面内容 + 底栏 + 一次性对话框。
 *
 * 业务都在 [LeafDocumentHost]（打开图纸）与 [LeafSettingsState]（设置项）里，
 * 这里只负责组装和生命周期（启动页、外部唤起、返回键）。
 */
@Composable
fun LeafApp(
    parserClient: ParserClient,
    settingsRepo: SettingsRepository,
    hooks: LeafThemeHooks,
    externalRef: ExternalRef?,
    onExternalHandled: () -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { DrawingRepository(context) }
    val nav = rememberLeafNavigator()
    val settings = rememberLeafSettingsState(settingsRepo)
    val fontStore = remember { FontStore(context) }
    // 记录表：唯一数据源，打开图纸后由 host 回写
    val recordsState = remember { mutableStateOf<List<DrawingRecord>>(emptyList()) }
    val document = rememberLeafDocumentHost(
        repo = repo,
        parser = parserClient,
        settings = settings,
        nav = nav,
        onRecords = { recordsState.value = it },
    )
    val state = remember {
        LeafAppState(
            context, repo, parserClient, settings, nav, fontStore, document, recordsState,
        )
    }

    LaunchedEffect(Unit) {
        state.loadLocalData()
        if (externalRef == null) {
            val auto = withContext(Dispatchers.IO) { SampleDrawings.takeFirstLaunchDefault(context) }
            if (auto != null) document.open(Uri.parse(auto))
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            document.open(uri)
        }
    }
    SideEffect { state.openFilePicker = { openLauncher.launch(arrayOf("*/*")) } }

    LaunchedEffect(externalRef) {
        val ref = externalRef ?: return@LaunchedEffect
        onExternalHandled()
        runCatching { Uri.parse(ref.uri) }.getOrNull()?.let(document::open)
    }

    // 启动页：约 1.1s 后进首页，期间已打开图纸（外部唤起）则跳过
    LaunchedEffect(Unit) {
        delay(1100)
        if (nav.page == LeafPage.SPLASH) nav.reset(LeafPage.HOME)
    }

    // 进程重建后目标已不在内存：回首页，而不是停在空页
    LaunchedEffect(
        nav.page,
        document.rasterFile,
        document.archiveFile,
        document.odaFile,
        document.model,
        document.loading,
        document.openFailed,
    ) {
        val staleViewer = nav.page == LeafPage.VIEWER &&
            document.model == null && !document.loading && !document.openFailed
        if (staleViewer ||
            (nav.page == LeafPage.ODA && document.odaFile == null) ||
            (nav.page == LeafPage.RASTER && document.rasterFile == null) ||
            (nav.page == LeafPage.ARCHIVE && document.archiveFile == null)
        ) {
            nav.reset(LeafPage.HOME)
        }
    }

    BackHandler(enabled = nav.page != LeafPage.HOME && nav.page != LeafPage.SPLASH) {
        when (nav.page) {
            LeafPage.VIEWER -> document.close()
            LeafPage.ODA -> document.closeOda()
            LeafPage.RASTER -> document.closeRaster()
            LeafPage.ARCHIVE -> document.closeArchive()
            else -> nav.back()
        }
    }

    state.crashLog?.let { log ->
        CrashLogDialog(
            onExport = { state.exportCrashLog(log) },
            onClose = { state.dismissCrashLog() },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = nav.page,
            animationSpec = tween(durationMillis = 180),
            label = "pageSwitch",
            modifier = Modifier.weight(1f),
        ) { target ->
            LeafPageHost(state = state, hooks = hooks, page = target)
        }

        if (nav.page.showBottomBar) {
            LeafBottomBar(selected = nav.page, onSelect = { nav.reset(it) })
        }
    }
}

/** 页面路由：只做分派，具体页面各自读 [LeafAppState]。 */
@Composable
private fun LeafPageHost(state: LeafAppState, hooks: LeafThemeHooks, page: LeafPage) {
    when (page) {
        LeafPage.HOME, LeafPage.FAVORITE, LeafPage.CALC, LeafPage.ME -> TabPageHost(state, page)
        LeafPage.SEARCH, LeafPage.VIEWER, LeafPage.ODA, LeafPage.RASTER, LeafPage.ARCHIVE,
        LeafPage.SETTINGS, LeafPage.HELP, LeafPage.FEEDBACK, LeafPage.LOGIN,
        LeafPage.MEMBER, LeafPage.RIGHTS, LeafPage.ORDERS,
        -> OverlayPageHost(state, hooks, page)
        else -> if (page.isCalcTool) CalcToolRoute(state, page) else SplashRoute()
    }
}

// ---- 本地数据与一次性动作：集中放在持有者类上，避免散落到每个页面 ----

private suspend fun LeafAppState.loadLocalData() {
    // 首次启动铺入内置示例，首页与收藏页不至于一张图都没有
    updateRecords(withContext(Dispatchers.IO) { SampleDrawings.seed(context, repo) })
    thumbCacheSize = withContext(Dispatchers.IO) { Thumbnails.diskUsage(context) }
    crashLog = withContext(Dispatchers.IO) { CrashLog.latest(context) }
    importedFonts = withContext(Dispatchers.IO) { fontStore.fonts() }
    withContext(Dispatchers.IO) { fontStore.restoreShx() }
    fallbackTypeface = withContext(Dispatchers.IO) { fontStore.defaultTypeface() }
    withContext(Dispatchers.IO) { runCatching { Thumbnails.defaultTypeface(context) } }
}

private fun LeafAppState.exportCrashLog(log: String) {
    crashLog = null
    CrashLog.clear(context)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, CrashLog.diagnostics(context) + "\n\n" + log)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}

private fun LeafAppState.dismissCrashLog() {
    crashLog = null
    CrashLog.clear(context)
}

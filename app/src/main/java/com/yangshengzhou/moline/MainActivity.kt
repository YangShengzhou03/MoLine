package com.yangshengzhou.moline

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.Layer
import com.yangshengzhou.moline.core.ParseStats
import com.yangshengzhou.moline.data.AnnotationRepository
import com.yangshengzhou.moline.data.CrashLog
import com.yangshengzhou.moline.data.DrawingRecord
import com.yangshengzhou.moline.data.DrawingRepository
import com.yangshengzhou.moline.data.FileSupport
import com.yangshengzhou.moline.data.FontStore
import com.yangshengzhou.moline.data.LanguageMode
import com.yangshengzhou.moline.data.SettingsRepository
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.data.locale
import com.yangshengzhou.moline.data.Thumbnails
import com.yangshengzhou.moline.engine.PdfExporter
import com.yangshengzhou.moline.parser.ParseSupport
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.navigation.LeafBottomBar
import com.yangshengzhou.moline.ui.navigation.LeafPage
import com.yangshengzhou.moline.ui.navigation.isOverlay
import com.yangshengzhou.moline.ui.navigation.showBottomBar
import com.yangshengzhou.moline.ui.screen.ArchiveScreen
import com.yangshengzhou.moline.ui.screen.CalcScreen
import com.yangshengzhou.moline.ui.screen.CalcToolPage
import com.yangshengzhou.moline.ui.screen.FavoritesScreen
import com.yangshengzhou.moline.ui.screen.HomeScreen
import com.yangshengzhou.moline.ui.screen.MoreScreen
import com.yangshengzhou.moline.ui.screen.RasterViewerScreen
import com.yangshengzhou.moline.ui.screen.SearchScreen
import com.yangshengzhou.moline.ui.screen.SplashScreen
import com.yangshengzhou.moline.ui.screen.ViewerScreen
import com.yangshengzhou.moline.ui.theme.MolineTheme
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "Moline/Main"

class MainActivity : ComponentActivity() {

    /**
     * 应用内语言（ADR-004）：默认跟随系统；用户在设置里选中文 / English 后按所选语言
     * 包装 Context，文案立即切换，无需系统级权限、无需联网。
     * attachBaseContext 在 Activity 创建与 recreate 时都会调用，切换语言即重建即可生效。
     */
    override fun attachBaseContext(newBase: Context) {
        val locale = SettingsRepository(newBase).language.locale
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private val parserClient = ParserClient(this)

    /** 外部「打开方式」唤起携带的图纸引用：onCreate 与 onNewIntent 统一写入（ADR-033）。
     *  stamp 保证同一文件重复打开也能触发重新加载（state 值不同才重启 LaunchedEffect）。 */
    private var externalRef by mutableStateOf<ExternalRef?>(null)

    /** 一次外部打开投递：uri + 纳秒时间戳（仅用于触发重组，非持久化）。 */
    data class ExternalRef(val uri: String, val stamp: Long = System.nanoTime())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 崩溃日志：主进程未处理异常落盘，下次启动询问是否导出（零权限、不自动上传）
        CrashLog.install(this)
        intent?.data?.let { externalRef = ExternalRef(it.toString()) }
        setContent {
            val settings = remember { SettingsRepository(this) }
            // 主题模式（ADR-027）：跟随系统 / 强制浅色 / 强制深色
            var themeMode by remember { mutableStateOf(settings.themeMode) }
            // 语言（ADR-004）：跟随系统 / 中文 / English；切换后重建 Activity 使文案立即生效
            var languageMode by remember { mutableStateOf(settings.language) }
            var keepScreenOn by remember { mutableStateOf(settings.keepScreenOn) }
            // 查看图纸时屏幕常亮（设置项实时生效）
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            val darkTheme = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            MolineTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LeafApp(
                        externalRef = externalRef,
                        onExternalHandled = { externalRef = null },
                        parserClient = parserClient,
                        settings = settings,
                        themeMode = themeMode,
                        keepScreenOn = keepScreenOn,
                        languageMode = languageMode,
                        onThemeChanged = {
                            themeMode = it
                            settings.themeMode = it
                        },
                        onLanguageChanged = {
                            languageMode = it
                            settings.language = it
                            recreate()
                        },
                        onKeepScreenOnChanged = {
                            keepScreenOn = it
                            settings.keepScreenOn = it
                        },
                    )
                }
            }
        }
    }

    /** 应用已在运行时再次从文件管理器打开图纸：复用实例直接加载（singleTask，ADR-033）。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.let { externalRef = ExternalRef(it.toString()) }
        }
    }
}

/** 读取 SAF 提供的真实显示文件名；失败时回退到 Uri 末段。 */
private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    }
}.getOrNull()

/**
 * 文件名兜底清洗：下载目录的 raw: Uri 末段是整条路径，
 * 直接展示会让顶栏标题变成 `raw:/sdcard/Download/x.dwg`。
 */
private fun cleanName(raw: String): String = raw.substringAfterLast('/').removePrefix("raw:")

/** 批量分享原文件：ACTION_SEND_MULTIPLE，携带全部记录的读授权。 */
private fun shareRecords(context: Context, records: List<DrawingRecord>) {
    runCatching {
        val uris = records.map { Uri.parse(it.uri) }
        val clip = ClipData.newRawUri(null, uris.first())
        for (uri in uris.drop(1)) clip.addItem(ClipData.Item(uri))
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }
}

/** 空白图纸模型：单「0」层、零实体、零包围盒（渲染器对空包围盒有守卫，ADR-025）。 */
private fun blankDrawingModel(): DrawingModel = DrawingModel(
    geometry = GeometryModel(
        vertices = FloatArray(0),
        entityTypes = IntArray(0),
        entityOffsets = IntArray(0),
        entityCounts = IntArray(0),
        layerIds = IntArray(0),
        colorIndices = IntArray(0),
        lineWidths = FloatArray(0),
        textEntities = emptyList(),
    ),
    layers = listOf(Layer(index = 0, name = "0", colorIndex = 7)),
    blocks = emptyMap(),
    inserts = emptyList(),
    bounds = BoundingBox(0f, 0f, 0f, 0f),
    skippedCount = 0,
    stats = ParseStats(format = "NEW", durationMs = 0, supportedCount = 0, skippedCount = 0),
)

/**
 * 内置 SHX 字体默认映射：源 SHX 名（大写）→ 打包字体文件名。
 * 参考项目 HiCAD 的 SHX 笔画字形未随仓库提供，且 Android 无法运行其 Node 笔画解析器，
 * 故符号类 SHX 用打包的符号 TTF；西文与中文工程字体统一用打包的中文字体（仿宋），
 * 全部来自 APK 内置字体，不使用系统字族（ADR-041）。用户在设置页自定义的映射优先于此表。
 */
private val DEFAULT_FONT_MAP = mapOf(
    "TXT.SHX" to "simfang.ttf",
    "SIMPLEX.SHX" to "simfang.ttf",
    "ISOCPEUR.SHX" to "simfang.ttf",
    "ISOCP.SHX" to "simfang.ttf",
    "GBENOR.SHX" to "simfang.ttf",
    "GBCBIG.SHX" to "simfang.ttf",
    "HZTXT.SHX" to "simfang.ttf",
    "MONOTXT.SHX" to "simfang.ttf",
    "ROMANS.SHX" to "simfang.ttf",
    "ROMAND.SHX" to "simfang.ttf",
    "ROMANC.SHX" to "simfang.ttf",
    "ROMANT.SHX" to "simfang.ttf",
    "ITALICC.SHX" to "simfang.ttf",
    "ITALICT.SHX" to "simfang.ttf",
    "LTYPSHP.SHX" to "symbol_iso.ttf",
    "SYMISO.SHX" to "symbol_iso.ttf",
    "SYMASME.SHX" to "symbol_asme.ttf",
    "GDT.SHX" to "symbol_asme.ttf",
    "AMGDT.SHX" to "symbol_asme.ttf",
    "MOSTAMP.SHX" to "PviewSymbol.ttf",
)

/** 构建字体替换解析器：源字体名 → 目标 Typeface；未映射或无源字体名回退到打包默认字体。 */
private fun buildFontResolver(
    store: FontStore,
    fontMap: Map<String, String>,
): (String) -> Typeface? = { file ->
    val key = file.trim().uppercase()
    val target = (fontMap[key] ?: DEFAULT_FONT_MAP[key])?.trim().orEmpty()
    if (target.isEmpty()) store.defaultTypeface() else resolveFontTarget(store, target) ?: store.defaultTypeface()
}

/** 解析替换目标：按字体文件名读取（内置或已导入），不使用系统字族。 */
private fun resolveFontTarget(store: FontStore, target: String): Typeface? = store.typeface(target)

@Composable
private fun LeafApp(
    externalRef: MainActivity.ExternalRef?,
    onExternalHandled: () -> Unit,
    parserClient: ParserClient,
    settings: SettingsRepository,
    themeMode: ThemeMode,
    keepScreenOn: Boolean,
    languageMode: LanguageMode,
    onThemeChanged: (ThemeMode) -> Unit,
    onLanguageChanged: (LanguageMode) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { DrawingRepository(context) }
    val annotationRepo = remember { AnnotationRepository(context) }

    // 导航（ADR-024/025）：单一枚举页面态 + 覆盖页来源页回退；冷启动先进启动页
    var page by rememberSaveable { mutableStateOf(LeafPage.SPLASH) }
    // 覆盖页（查看/搜索）的返回目标：进入覆盖页之前的那个页面
    var overlayReturnPage by rememberSaveable { mutableStateOf(LeafPage.HOME) }
    // 底部「新建/打开」展开菜单
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }

    var model by remember { mutableStateOf<DrawingModel?>(null) }
    var loading by remember { mutableStateOf(false) }
    // 加载进度百分比（0-100）：复制阶段为真实字节进度，解析阶段为时间推算的预估进度
    var loadProgress by remember { mutableIntStateOf(0) }
    var openFailed by remember { mutableStateOf(false) }
    var currentUri by remember { mutableStateOf<Uri?>(null) }
    var currentName by remember { mutableStateOf<String?>(null) }
    var parseJob by remember { mutableStateOf<Job?>(null) }
    var records by remember { mutableStateOf<List<DrawingRecord>>(emptyList()) }
    var measureUnit by remember { mutableStateOf(settings.measureUnit) }
    var exportFactor by remember { mutableIntStateOf(settings.exportFactor) }
    // 首页多选模式：操作栏替换底部导航
    var homeSelecting by remember { mutableStateOf(false) }
    // 搜索历史（持久化于 SettingsRepository，这里仅镜像刷新 UI）
    var searchHistory by remember { mutableStateOf(settings.searchHistory) }
    var showGrid by remember { mutableStateOf(settings.showGrid) }
    var lineWidths by remember { mutableStateOf(settings.lineWidths) }
    var textScale by remember { mutableIntStateOf(settings.textScale) }
    var measureDecimals by remember { mutableIntStateOf(settings.measureDecimals) }
    var snapEnabled by remember { mutableStateOf(settings.snapEnabled) }
    // 字体替换：源字体名 → 目标（系统字族或已导入字体文件）
    val fontStore = remember { FontStore(context) }
    var fontMap by remember { mutableStateOf(settings.fontMap) }
    // 首次组合不做磁盘/资产 IO：列表与内置字体复制、默认字体读取全部延到 IO 线程
    var importedFonts by remember { mutableStateOf<List<String>>(emptyList()) }
    // 字体替换解析器：源字体名（大写）→ 设置映射 → 打包字体
    val fontResolver = remember(fontMap, importedFonts) { buildFontResolver(fontStore, fontMap) }
    // 无字体命中时的兜底字体（打包仿宋，避免落到系统字族）；异步加载完成后回填
    var fallbackTypeface by remember { mutableStateOf<Typeface?>(null) }
    // 图纸对比：第二张图纸（叠加对比用，不改变当前打开的图纸与页面）
    var compareModel by remember { mutableStateOf<DrawingModel?>(null) }
    var compareName by remember { mutableStateOf<String?>(null) }
    var compareEnabled by remember { mutableStateOf(false) }
    // 缩略图磁盘缓存占用（设置页数据子页展示）；null = 计算中
    var thumbCacheSize by remember { mutableStateOf<Long?>(null) }
    var pendingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // 上次查看位置（同图纸重开恢复）、图层显隐记忆与解析失败诊断信息
    var savedViewState by remember { mutableStateOf<FloatArray?>(null) }
    var savedHiddenLayers by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var parseDiag by remember { mutableStateOf<String?>(null) }
    var layerCounts by remember { mutableStateOf(IntArray(0)) }
    // 打开图纸的后台任务绝不允许把异常抛成进程崩溃，统一降级为"打开失败 + 重试"
    val loadCrashHandler = remember {
        CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "load document failed", e)
            loading = false
            openFailed = true
            parseDiag = e.message ?: e.javaClass.simpleName
        }
    }
    var pendingPdf by remember { mutableStateOf<ByteArray?>(null) }
    // BOM（块属性明细表）CSV 文本，写文件由 SAF 完成
    var pendingCsv by remember { mutableStateOf<String?>(null) }
    // 测量报告 PDF 字节，写文件由 SAF 完成
    var pendingReport by remember { mutableStateOf<ByteArray?>(null) }
    /** 栅格查看（位图/PDF）当前文件与格式：非空时进入 RASTER 页。 */
    var rasterFile by remember { mutableStateOf<File?>(null) }
    /** 压缩包浏览当前文件：非空时进入 ARCHIVE 页。 */
    var archiveFile by remember { mutableStateOf<File?>(null) }
    var rasterKind by remember { mutableStateOf("PNG") }
    var rasterName by remember { mutableStateOf("") }
    // 批量「转PDF」待处理的记录，选择目标目录后逐个解析并写出
    var pendingPdfRecords by remember { mutableStateOf<List<DrawingRecord>>(emptyList()) }
    // 评分引导（累计打开图纸达到阈值后，回首页时一次性温和提示）
    var showRatingAsk by remember { mutableStateOf(false) }
    // 上次崩溃日志：本次启动询问是否导出，处理完即清除
    var crashLog by remember { mutableStateOf<String?>(null) }

    // 启动后异步统计一次缓存占用；清除后重算
    LaunchedEffect(Unit) {
        thumbCacheSize = withContext(Dispatchers.IO) { Thumbnails.diskUsage(context) }
        // 上次崩溃日志：仅在确实存在时提示，避免每次启动打扰
        crashLog = withContext(Dispatchers.IO) { CrashLog.latest(context) }
    }

    // 本地数据（记录表 / 字体清单 / 默认字体）异步加载：避免在首次组合的主线程做
    // SharedPreferences、assets 复制与文件遍历 IO，消除冷启动卡顿与 ANR 风险
    LaunchedEffect(Unit) {
        records = withContext(Dispatchers.IO) { repo.all() }
        importedFonts = withContext(Dispatchers.IO) { fontStore.fonts() }
        withContext(Dispatchers.IO) { fontStore.restoreShx() }
        fallbackTypeface = withContext(Dispatchers.IO) { fontStore.defaultTypeface() }
        // 预热缩略图兜底字体（约 10MB assets）：首次解析放 IO，避免首帧主线程阻塞
        withContext(Dispatchers.IO) { runCatching { Thumbnails.defaultTypeface(context) } }
    }

    val favorites = remember(records) { records.filter { it.favorite } }
    val isFavorite = currentUri != null && favorites.any { it.uri == currentUri.toString() }

    // 覆盖页（查看/搜索）打开时记住来源页，返回键回到来源；其余页面即来源。
    // 启动页（SPLASH）不做来源：否则从启动页直接打开图纸后返回会停在启动页且再无跳转。
    LaunchedEffect(page) {
        if (page != LeafPage.SPLASH && !page.isOverlay) overlayReturnPage = page
    }

    // 评分引导：累计成功打开 ≥ 8 张图纸后，回到首页时一次性温和提示（可永久关闭）
    LaunchedEffect(page) {
        if (page == LeafPage.HOME && settings.openCount >= 8 && !settings.ratingDismissed) {
            showRatingAsk = true
        }
    }

    if (showRatingAsk && page == LeafPage.HOME) {
        AlertDialog(
            onDismissRequest = { showRatingAsk = false },
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.rating_title)) },
            text = { Text(stringResource(R.string.rating_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showRatingAsk = false
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + context.packageName)),
                        )
                    }.onFailure {
                        Toast.makeText(context, R.string.rating_no_market, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.rating_go)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showRatingAsk = false }) {
                        Text(stringResource(R.string.rating_later))
                    }
                    TextButton(onClick = {
                        showRatingAsk = false
                        settings.ratingDismissed = true
                    }) { Text(stringResource(R.string.rating_never)) }
                }
            },
        )
    }

    // 上次崩溃日志：仅本地导出，不自动上传；分享动作由用户在应用外完成
    if (crashLog != null) {
        AlertDialog(
            onDismissRequest = {},
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.crash_title)) },
            text = {
                Text(
                    text = stringResource(R.string.crash_text),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val log = crashLog
                    crashLog = null
                    CrashLog.clear(context)
                    if (log != null) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_TEXT,
                                CrashLog.diagnostics(context) + "\n\n" + log,
                            )
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, null)) }
                    }
                }) { Text(stringResource(R.string.crash_export)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    crashLog = null
                    CrashLog.clear(context)
                }) { Text(stringResource(R.string.crash_close)) }
            },
        )
    }

    fun loadDocument(uri: Uri, displayName: String? = null) {
        val name = cleanName(
            displayName
                ?: queryDisplayName(context, uri)
                ?: uri.lastPathSegment
                ?: uri.toString(),
        )
        // 查看页返回目标 = 打开时的页面（如搜索列表）；重试时保持不变。
        // 启动页直接打开图纸时回退目标取首页，避免停在启动页。
        if (page != LeafPage.VIEWER) {
            overlayReturnPage = if (page == LeafPage.SPLASH) LeafPage.HOME else page
        }
        currentUri = uri
        currentName = name
        loading = true
        loadProgress = 0
        openFailed = false
        model = null
        rasterFile = null
        archiveFile = null
        // 切换图纸时清除对比层，避免上一张的对比图纸串到新图
        compareModel = null
        compareName = null
        compareEnabled = false
        // 取上次查看位置与图层显隐：解析成功后由渲染线程在 fit 之后恢复
        savedViewState = settings.loadViewState(uri.toString())
        savedHiddenLayers = settings.loadLayerState(uri.toString())
        parseDiag = null
        parseJob?.cancel()
        page = LeafPage.VIEWER
        parseJob = scope.launch(Dispatchers.IO + loadCrashHandler) {
            // 复制阶段 0-40%：快照新鲜（存在且大小一致）直接复用，秒开且不依赖 SAF 授权
            val snapshot = if (FileSupport.hasFreshSnapshot(context, uri)) {
                loadProgress = 40
                FileSupport.snapshotFile(context, uri)
            } else {
                FileSupport.copyUriToFile(context, uri) { copied, total ->
                    if (total > 0) loadProgress = ((copied * 40 / total).toInt()).coerceIn(0, 39)
                }?.also {
                    loadProgress = 40
                }
            }
            // 栅格类（位图 / PDF）：不进矢量解析，直接进独立查看屏
            val snapshotFormat = if (snapshot != null) ParseSupport.formatOf(snapshot) else null
            if (snapshot != null && snapshotFormat != null && ParseSupport.isRaster(snapshotFormat)) {
                // 记录读写在 IO 线程完成，主线程只负责更新状态
                repo.touch(uri.toString(), name)
                val updated = repo.all()
                withContext(Dispatchers.Main) {
                    loadProgress = 100
                    loading = false
                    rasterFile = snapshot
                    rasterKind = snapshotFormat
                    rasterName = name
                    archiveFile = null
                    records = updated
                    page = LeafPage.RASTER
                }
                return@launch
            }
            if (snapshotFormat == "ZIP" && snapshot != null) {
                repo.touch(uri.toString(), name)
                val updated = repo.all()
                withContext(Dispatchers.Main) {
                    loadProgress = 100
                    loading = false
                    archiveFile = snapshot
                    rasterFile = null
                    records = updated
                    page = LeafPage.ARCHIVE
                }
                return@launch
            }
            var parsed: DrawingModel? = null
            var diag: String? = null
            if (snapshot != null) {
                // 解析阶段 40-95%：native 解析无细粒度回调，按耗时推算预估进度
                val startAt = System.currentTimeMillis()
                val progressTicker = launch {
                    while (true) {
                        delay(200)
                        val elapsed = System.currentTimeMillis() - startAt
                        loadProgress = (40 + 55.0 * (1 - kotlin.math.exp(-elapsed / 8000.0)))
                            .toInt().coerceIn(40, 95)
                    }
                }
                val outcome = parserClient.parseDetailed(snapshot.absolutePath)
                parsed = outcome.model
                diag = outcome.error
                progressTicker.cancel()
            } else {
                diag = "snapshot copy failed"
            }
            // 图层计数（百万级实体扫描）与记录读写都留在 IO 线程，主线程只赋值
            val counts = parsed?.let { m ->
                IntArray(m.layers.size).also { c ->
                    for (id in m.geometry.layerIds) if (id in c.indices) c[id]++
                }
            }
            val updated = if (parsed != null) {
                repo.touch(uri.toString(), name)
                repo.all()
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                loadProgress = 100
                loading = false
                if (parsed == null) {
                    openFailed = true
                    parseDiag = diag
                } else {
                    parseDiag = null
                    settings.openCount = settings.openCount + 1
                    model = parsed
                    counts?.let { layerCounts = it }
                    updated?.let { records = it }
                }
            }
        }
    }

    /** 加载用于对比的第二张图纸：只解析建模，不切换当前图纸与页面。 */
    fun loadCompareDocument(uri: Uri) {
        val name = cleanName(
            queryDisplayName(context, uri)
                ?: uri.lastPathSegment
                ?: uri.toString(),
        )
        scope.launch(Dispatchers.IO) {
            val snapshot = if (FileSupport.hasFreshSnapshot(context, uri)) {
                FileSupport.snapshotFile(context, uri)
            } else {
                FileSupport.copyUriToFile(context, uri)
            }
            val cmp = if (snapshot != null) parserClient.parse(snapshot.absolutePath) else null
            withContext(Dispatchers.Main) {
                if (cmp == null) {
                    Toast.makeText(context, R.string.open_failed, Toast.LENGTH_SHORT).show()
                } else {
                    compareModel = cmp
                    compareName = name
                    compareEnabled = true
                }
            }
        }
    }

    /**
     * 查看页返回：加载中视为放弃本次打开——终止解析协程并退回来源页（无「取消」按钮，
     * 左滑返回 / 顶栏返回即取消）；已加载完成后正常回退。
     */
    fun cancelParse() {
        parseJob?.cancel()
        parseJob = null
        loading = false
        loadProgress = 0
        model = null
        openFailed = false
        parseDiag = null
        page = overlayReturnPage
    }

    /** 新建空白图纸：直接构建空模型进入查看页（ADR-025）。 */
    fun createBlankDrawing() {
        if (page != LeafPage.VIEWER) {
            overlayReturnPage = if (page == LeafPage.SPLASH) LeafPage.HOME else page
        }
        currentUri = null
        currentName = context.getString(R.string.unnamed_drawing)
        loading = false
        openFailed = false
        parseJob?.cancel()
        parseJob = null
        compareModel = null
        compareName = null
        compareEnabled = false
        // 清空上一张图的视图/图层/统计状态，避免空白图继承旧图纸
        savedViewState = null
        savedHiddenLayers = emptySet()
        layerCounts = IntArray(0)
        parseDiag = null
        model = blankDrawingModel()
        page = LeafPage.VIEWER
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
            loadDocument(uri)
        }
    }
    val openFile: () -> Unit = remember(openLauncher) {
        { openLauncher.launch(arrayOf("*/*")) }
    }

    // 图纸对比：选择第二张图纸（仅解析建模，不切换当前图纸）
    val compareLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) loadCompareDocument(uri)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val bitmap = pendingBitmap
        pendingBitmap = null
        if (uri != null && bitmap != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val out = context.contentResolver.openOutputStream(uri) ?: return@runCatching false
                    out.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) R.string.export_done else R.string.export_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val bytes = pendingPdf
        pendingPdf = null
        if (uri != null && bytes != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) R.string.export_done else R.string.export_pdf_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // BOM（块属性明细表）CSV 导出：本地生成文本，SAF 选路径写盘
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val csv = pendingCsv
        pendingCsv = null
        if (uri != null && csv != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) R.string.export_done else R.string.bom_export_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // 测量报告 PDF 导出
    val reportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val bytes = pendingReport
        pendingReport = null
        if (uri != null && bytes != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) R.string.export_done else R.string.export_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // 批量「转PDF」：用户选择目标目录后，逐条解析并写出 <文件名>.pdf
    val pdfDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        val records = pendingPdfRecords
        pendingPdfRecords = emptyList()
        if (treeUri != null && records.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                var ok = 0
                var fail = 0
                for (record in records) {
                    val uri = Uri.parse(record.uri)
                    // 快照新鲜直接复用；否则复制（持久快照，供后续重开复用）
                    val source = if (FileSupport.hasFreshSnapshot(context, uri)) {
                        FileSupport.snapshotFile(context, uri)
                    } else {
                        FileSupport.copyUriToFile(context, uri)
                    }
                    if (source == null) { fail++; continue }
                    val model = parserClient.parse(source.absolutePath)
                    if (model == null) { fail++; continue }
                    val bytes = PdfExporter.export(
                        model, emptySet(),
                        fontResolver = fontResolver, fallbackTypeface = fallbackTypeface,
                    )
                    if (bytes == null) { fail++; continue }
                    val docUri = runCatching {
                        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                        DocumentsContract.createDocument(
                            context.contentResolver,
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId),
                            "application/pdf",
                            record.name.substringBeforeLast('.') + ".pdf",
                        )
                    }.getOrNull()
                    val written = docUri != null && runCatching {
                        context.contentResolver.openOutputStream(docUri)?.use { it.write(bytes) } != null
                    }.getOrDefault(false)
                    if (written) ok++ else fail++
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (fail == 0) {
                            context.getString(R.string.batch_pdf_done, ok)
                        } else {
                            context.getString(R.string.batch_pdf_partial, ok, fail)
                        },
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    // 外部「打开方式」唤起：冷启动跳过启动页直接开图；热启动（onNewIntent）同一文件也重新加载
    LaunchedEffect(externalRef) {
        val ref = externalRef ?: return@LaunchedEffect
        // 处理完立即清空，避免配置变更/重建时重复打开旧 intent 的图纸
        onExternalHandled()
        runCatching { Uri.parse(ref.uri) }.getOrNull()?.let { loadDocument(it) }
    }

    // 启动页：约 1.1s 后进首页；期间若已打开/新建图纸（外部唤起）则跳过
    LaunchedEffect(Unit) {
        delay(1100)
        if (page == LeafPage.SPLASH) page = LeafPage.HOME
    }

    BackHandler(enabled = page != LeafPage.HOME && page != LeafPage.SPLASH) {
        if (page == LeafPage.VIEWER && loading) {
            // 加载中返回 = 取消打开，避免后台残留解析协程悄悄写库
            cancelParse()
        } else {
            page = if (page.isOverlay) overlayReturnPage else LeafPage.HOME
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = page,
            animationSpec = tween(durationMillis = 180),
            label = "pageSwitch",
            modifier = Modifier.weight(1f),
        ) { target ->
            Box(modifier = Modifier.fillMaxSize()) {
                when (target) {
                    LeafPage.SPLASH -> SplashScreen()
                    LeafPage.RASTER -> {
                        val raster = rasterFile
                        if (raster != null) {
                            RasterViewerScreen(
                                file = raster,
                                kind = rasterKind,
                                name = rasterName.ifBlank { currentName.orEmpty() },
                                onBack = {
                                    rasterFile = null
                                    page = overlayReturnPage
                                },
                            )
                        } else {
                            // 状态丢失（进程重建）时回退首页
                            page = LeafPage.HOME
                        }
                    }
                    LeafPage.ARCHIVE -> {
                        val archive = archiveFile
                        if (archive != null) {
                            ArchiveScreen(
                                file = archive,
                                onOpenEntry = { entry, entryName ->
                                    archiveFile = null
                                    loadDocument(Uri.fromFile(entry), entryName)
                                },
                                onBack = {
                                    archiveFile = null
                                    page = overlayReturnPage
                                },
                            )
                        } else {
                            page = LeafPage.HOME
                        }
                    }
                    LeafPage.VIEWER -> ViewerScreen(
                        model = model,
                        loading = loading,
                        loadProgress = loadProgress,
                        openFailed = openFailed,
                        parseDiag = parseDiag,
                        currentName = currentName,
                        isFavorite = isFavorite,
                        measureUnit = measureUnit,
                        exportFactor = exportFactor,
                        onExportFactorChange = {
                            exportFactor = it
                            settings.exportFactor = it
                        },
                        showGrid = showGrid,
                        lineWidths = lineWidths,
                        textScale = when (textScale) { 1 -> 1f; 2 -> 1.4f; else -> 1.8f },
                        fontResolver = fontResolver,
                        fallbackTypeface = fallbackTypeface,
                        measureDecimals = measureDecimals,
                        snapEnabled = snapEnabled,
                        onSnapEnabledChange = {
                            snapEnabled = it
                            settings.snapEnabled = it
                        },
                        compareModel = compareModel,
                        compareName = compareName,
                        compareEnabled = compareEnabled,
                        onComparePick = { compareLauncher.launch(arrayOf("*/*")) },
                        onCompareToggle = { compareEnabled = it },
                        onCompareClear = {
                            compareModel = null
                            compareName = null
                            compareEnabled = false
                        },
                        savedViewState = savedViewState,
                        onSaveViewState = { cx, cy, scale ->
                            currentUri?.let { settings.saveViewState(it.toString(), cx, cy, scale) }
                        },
                        savedHiddenLayers = savedHiddenLayers,
                        onHiddenLayersChange = { hidden ->
                            currentUri?.let { settings.saveLayerState(it.toString(), hidden) }
                        },
                        layerCounts = layerCounts,
                        onLoadAnnotations = { layout ->
                            currentUri?.let { annotationRepo.load(it.toString() + "#" + layout) } ?: emptyList()
                        },
                        onSaveAnnotations = { layout, items ->
                            currentUri?.let { annotationRepo.save(it.toString() + "#" + layout, items) }
                        },
                        onBack = { if (loading) cancelParse() else page = overlayReturnPage },
                        onRetry = { currentUri?.let { loadDocument(it) } },
                        onToggleFavorite = {
                            val uri = currentUri ?: return@ViewerScreen
                            repo.setFavorite(uri.toString(), !isFavorite)
                            records = repo.all()
                        },
                        onExport = { bitmap ->
                            pendingBitmap = bitmap
                            exportLauncher.launch(context.getString(R.string.export_file_name))
                        },
                        onExportPdf = { bytes ->
                            pendingPdf = bytes
                            exportPdfLauncher.launch(context.getString(R.string.export_file_name_pdf))
                        },
                        onExportCsv = { csv ->
                            pendingCsv = csv
                            csvLauncher.launch(context.getString(R.string.export_file_name_csv))
                        },
                        onExportReportPdf = { bytes ->
                            pendingReport = bytes
                            reportPdfLauncher.launch(context.getString(R.string.export_file_name_report))
                        },
                    )
                    LeafPage.SEARCH -> SearchScreen(
                        records = records,
                        client = parserClient,
                        history = searchHistory,
                        onBack = { page = overlayReturnPage },
                        onOpenRecord = { loadDocument(Uri.parse(it.uri)) },
                        onRecordQuery = { query ->
                            settings.addSearchQuery(query)
                            searchHistory = settings.searchHistory
                        },
                        onClearHistory = {
                            settings.clearSearchHistory()
                            searchHistory = settings.searchHistory
                        },
                    )
                    LeafPage.HOME -> HomeScreen(
                        recents = records,
                        favorites = favorites,
                        client = parserClient,
                        onOpen = openFile,
                        onOpenSearch = { page = LeafPage.SEARCH },
                        onOpenRecord = { loadDocument(Uri.parse(it.uri)) },
                        onBatchShare = { batch -> shareRecords(context, batch) },
                        onBatchFavorite = { batch ->
                            batch.forEach { repo.setFavorite(it.uri, true) }
                            records = repo.all()
                            Toast.makeText(context, R.string.batch_favorited, Toast.LENGTH_SHORT).show()
                        },
                        onBatchRemove = { batch ->
                            batch.forEach {
                                repo.remove(it.uri)
                                FileSupport.deleteSnapshot(context, Uri.parse(it.uri))
                                settings.clearDrawingState(it.uri)
                            }
                            records = repo.all()
                            Toast.makeText(context, R.string.records_removed, Toast.LENGTH_SHORT).show()
                        },
                        onBatchExportPdf = { batch ->
                            pendingPdfRecords = batch
                            pdfDirLauncher.launch(null)
                        },
                        onSelectionModeChange = { homeSelecting = it },
                    )
                    LeafPage.FAVORITE -> FavoritesScreen(
                        favorites = favorites,
                        client = parserClient,
                        onOpenFile = openFile,
                        onOpen = { loadDocument(Uri.parse(it.uri)) },
                        onUnfavorite = {
                            repo.setFavorite(it.uri, false)
                            records = repo.all()
                        },
                    )
                    LeafPage.CALC -> CalcScreen(onOpen = { page = it })
                    LeafPage.CALC_EXPR -> CalcToolPage(LeafPage.CALC_EXPR, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.CALC_SCALE -> CalcToolPage(LeafPage.CALC_SCALE, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.CALC_CONVERT -> CalcToolPage(LeafPage.CALC_CONVERT, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.CALC_DMS -> CalcToolPage(LeafPage.CALC_DMS, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.CALC_ENGINEER -> CalcToolPage(LeafPage.CALC_ENGINEER, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.CALC_GEO -> CalcToolPage(LeafPage.CALC_GEO, measureDecimals, onBack = { page = overlayReturnPage })
                    LeafPage.ME -> MoreScreen(
                        measureUnit = measureUnit,
                        exportFactor = exportFactor,
                        themeMode = themeMode,
                        keepScreenOn = keepScreenOn,
                        languageMode = languageMode,
                        thumbCacheSize = thumbCacheSize,
                        recordCount = records.count { !it.favorite },
                        showGrid = showGrid,
                        lineWidths = lineWidths,
                        textScale = textScale,
                        measureDecimals = measureDecimals,
                        fontStore = fontStore,
                        fontMap = fontMap,
                        importedFonts = importedFonts,
                        onUnitChange = {
                            measureUnit = it
                            settings.measureUnit = it
                        },
                        onFactorChange = {
                            exportFactor = it
                            settings.exportFactor = it
                        },
                        onThemeChange = onThemeChanged,
                        onLanguageChange = onLanguageChanged,
                        onShowGridChange = {
                            showGrid = it
                            settings.showGrid = it
                        },
                        onLineWidthsChange = {
                            lineWidths = it
                            settings.lineWidths = it
                        },
                        onTextScaleChange = {
                            textScale = it
                            settings.textScale = it
                        },
                        onMeasureDecimalsChange = {
                            measureDecimals = it
                            settings.measureDecimals = it
                        },
                        onFontMapChange = {
                            fontMap = it
                            settings.fontMap = it
                        },
                        onImportedFontsChange = { importedFonts = it },
                        onKeepScreenOnChange = onKeepScreenOnChanged,
                        onClearThumbCache = {
                            scope.launch(Dispatchers.IO) {
                                Thumbnails.clear(context)
                                thumbCacheSize = Thumbnails.diskUsage(context)
                            }
                            Toast.makeText(context, R.string.thumbs_cleared, Toast.LENGTH_SHORT).show()
                        },
                        onClearHistory = {
                            val removed = records.filterNot { it.favorite }
                            repo.clearHistory()
                            removed.forEach {
                                FileSupport.deleteSnapshot(context, Uri.parse(it.uri))
                            }
                            records = repo.all()
                        },
                    )
                }
            }
        }

        // 多选模式下操作栏占据底栏位置，原导航栏隐藏
        if (page.showBottomBar && !(page == LeafPage.HOME && homeSelecting)) {
            LeafBottomBar(
                selected = page,
                onSelect = { page = it },
                onAdd = { showCreateSheet = true },
            )
        }
    }

    // 「新建 / 打开」底部展开菜单（ADR-025）
    if (showCreateSheet) {
        CreateSheet(
            onDismiss = { showCreateSheet = false },
            onOpenDrawing = {
                showCreateSheet = false
                openFile()
            },
            onNewDrawing = {
                showCreateSheet = false
                createBlankDrawing()
            },
        )
    }
}

/** 底部展开菜单：打开图纸 / 新建空白图纸。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateSheet(
    onDismiss: () -> Unit,
    onOpenDrawing: () -> Unit,
    onNewDrawing: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = LeafRadius.Sheet,
    ) {
        Text(
            text = stringResource(R.string.create_sheet_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH),
        )
        Spacer(Modifier.height(12.dp))
        SheetOption(
            icon = Icons.Rounded.FolderOpen,
            title = stringResource(R.string.open_drawing),
            subtitle = stringResource(R.string.open_drawing_hint),
            onClick = onOpenDrawing,
        )
        SheetOption(
            icon = Icons.AutoMirrored.Rounded.NoteAdd,
            title = stringResource(R.string.new_drawing),
            subtitle = stringResource(R.string.new_drawing_hint),
            onClick = onNewDrawing,
        )
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** 展开菜单选项行：浅蓝圆底图标 + 标题/说明 + 箭头。 */
@Composable
private fun SheetOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = LeafSpacing.ScreenH, vertical = 12.dp),
    ) {
        LeafTintedIconCircle(icon = icon, circleSize = 44, iconSize = 22)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

package com.yangshengzhou.moline.ui.screen.viewer

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.core.AciPalette
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.TextEntity
import com.yangshengzhou.moline.data.DrawingConvert
import com.yangshengzhou.moline.modou.ModouCanvas
import com.yangshengzhou.moline.modou.ModouPicker
import com.yangshengzhou.moline.modou.ModouStats
import com.yangshengzhou.moline.modoubridge.MolineTextTraits
import com.yangshengzhou.moline.modoubridge.MolineTraits
import com.yangshengzhou.moline.ui.component.LayerPanel
import com.yangshengzhou.moline.ui.theme.LeafColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.hypot

private const val DARK_CANVAS = 0xFF202830.toInt()
private const val LIGHT_CANVAS = 0xFFF7F8FA.toInt()
private val CHROME_INK = Color(0xFFE5E6EB)
// 画布上的强调色用品牌亮青，深色底与白底都够亮
private val MEASURE_ACCENT = LeafColors.BrandBright
private val SNAP_ENDPOINT = Color(0xFF3DD68C)
private val SNAP_MIDPOINT = Color(0xFFFFB020)

private enum class ToolMode { NONE, MEASURE, PICK }

/**
 * 图纸查看器：墨斗 GPU 渲染链路，负责缩放平移、测距、属性拾取与图层面板。
 */
@Composable
fun ModouViewerScreen(
    model: DrawingModel?,
    loading: Boolean,
    openFailed: Boolean,
    name: String,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    fontResolver: ((String) -> Typeface?)? = null,
    fallbackTypeface: Typeface? = null,
    showGrid: Boolean = false,
    onShowGridChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 默认白底图纸（与浩辰/HiCAD 一致：图层色就是 ACI 原色，辨识度最高）
    var darkCanvas by rememberSaveable { mutableStateOf(false) }
    var gridOn by rememberSaveable { mutableStateOf(showGrid) }
    var showSearch by remember { mutableStateOf(false) }
    var hiddenLayers by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var mode by rememberSaveable { mutableStateOf(ToolMode.NONE) }
    var firstPoint by remember { mutableStateOf<DoubleArray?>(null) }
    var secondPoint by remember { mutableStateOf<DoubleArray?>(null) }
    var firstSnap by remember { mutableStateOf<ModouPicker.Snap.Kind?>(null) }
    var secondSnap by remember { mutableStateOf<ModouPicker.Snap.Kind?>(null) }
    var pick by remember { mutableStateOf<ModouPicker.Pick?>(null) }
    var showLayers by remember { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var stats by remember { mutableStateOf<ModouStats?>(null) }
    var exporting by remember { mutableStateOf(false) }
    // 测量显示：小数位与单位（对标 ODA 的 OdDb::setDimstyleData 里的单位/精度）
    var decimals by rememberSaveable { mutableIntStateOf(3) }
    var unitLabel by rememberSaveable { mutableStateOf("") }
    // 图纸坐标一律是毫米，切到「米」时数值要跟着换算，不能只改后缀
    fun fmt(v: Double): String = formatLength(v * if (unitLabel == " m") 0.001 else 1.0, decimals) + unitLabel

    fun exportDrawing(target: DrawingConvert.Target) {
        val m = model ?: return
        if (exporting) return
        exporting = true
        val hidden = hiddenLayers
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                DrawingConvert.convertModel(
                    context = context.applicationContext,
                    model = m,
                    name = name,
                    target = target,
                    fontResolver = fontResolver,
                    fallbackTypeface = fallbackTypeface,
                    hidden = hidden,
                )
            }
            exporting = false
            val msg = when (outcome) {
                is DrawingConvert.Outcome.Saved ->
                    context.getString(R.string.convert_done, outcome.displayName)
                DrawingConvert.Outcome.Unsupported -> context.getString(R.string.convert_failed_dwg_device)
                DrawingConvert.Outcome.ParseFailed -> context.getString(R.string.convert_failed_parse)
                DrawingConvert.Outcome.RenderFailed -> context.getString(R.string.convert_failed_render)
                DrawingConvert.Outcome.SaveFailed -> context.getString(R.string.convert_failed_save)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val canvasView = remember(context) {
        ModouCanvas(context).apply { canvasBackground = LIGHT_CANVAS }
    }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // 跟随系统字号缩放，等于 Compose 的 sp → px
            textSize = 11f * context.resources.displayMetrics.density *
                context.resources.configuration.fontScale
            color = android.graphics.Color.BLACK
        }
    }

    // 模型 / 底色变化 → 重建显示列表并绑定文字层
    val viewPrefs = remember { context.getSharedPreferences("modou_view", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(model, darkCanvas) {
        val m = model ?: return@LaunchedEffect
        val whiteCanvas = !darkCanvas
        canvasView.canvasBackground = if (darkCanvas) DARK_CANVAS else LIGHT_CANVAS
        canvasView.setDrawing(
            m,
            MolineTraits(m, whiteCanvas = whiteCanvas),
            MolineTextTraits(m, whiteCanvas = whiteCanvas),
        )
        canvasView.setHiddenLayers(hiddenLayers)
        // 同一张图第二次打开时回到上次的位置（和浩辰/ODA 的"视图记忆"一致）
        val key = "view:$name"
        val saved = viewPrefs.getString(key, null)
        var restored = false
        if (saved != null) {
            val parts = saved.split(',')
            if (parts.size == 3) {
                val sc = parts[0].toFloatOrNull()
                val ox = parts[1].toDoubleOrNull()
                val oy = parts[2].toDoubleOrNull()
                if (sc != null && ox != null && oy != null) {
                    canvasView.restoreView(sc, ox, oy)
                    restored = true
                }
            }
        }
        // 大图纸默认 100% 打开（只看局部、少建瓦片，首屏更快）；小图纸整图适配
        if (!restored) canvasView.startActualSize()
        firstPoint = null
        secondPoint = null
        firstSnap = null
        secondSnap = null
        pick = null
        textPaint.color = if (darkCanvas) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    }

    // 离开页面时记住视图
    DisposableEffect(name) {
        onDispose {
            val snap = canvasView.cameraSnapshot()
            val key = "view:$name"
            viewPrefs.edit()
                .putString(key, "${snap.scale},${snap.originX},${snap.originY}")
                .commit()
        }
    }

    // 相机变化后防抖落盘：进程被杀也不会丢视图。
    // 不再用 LaunchedEffect(tick) —— 拖动时每帧都会取消、重启一个协程；改成低频轮询，值变才写。
    LaunchedEffect(name, model) {
        if (model == null) return@LaunchedEffect
        var last = ""
        while (true) {
            kotlinx.coroutines.delay(700)
            val snap = canvasView.cameraSnapshot()
            val value = "${snap.scale},${snap.originX},${snap.originY}"
            if (value != last) {
                last = value
                viewPrefs.edit().putString("view:$name", value).apply()
            }
        }
    }

    LaunchedEffect(hiddenLayers) {
        canvasView.setHiddenLayers(hiddenLayers)
    }

    LaunchedEffect(gridOn) {
        canvasView.setGridVisible(gridOn)
    }

    LaunchedEffect(mode) {
        if (mode != ToolMode.MEASURE) {
            firstPoint = null
            secondPoint = null
            firstSnap = null
            secondSnap = null
        }
        if (mode != ToolMode.PICK) pick = null
    }

    LaunchedEffect(showStats) {
        while (showStats) {
            stats = canvasView.stats()
            kotlinx.coroutines.delay(500)
        }
    }

    // 只有叠层真的有内容时才订阅相机变化：否则拖动时每帧写一次 state 白刷一帧 Compose
    val overlayVisible = (mode == ToolMode.MEASURE && firstPoint != null) || pick != null
    canvasView.onCameraChanged = if (overlayVisible) ({ tick++ }) else null
    canvasView.onTap = { sx, sy ->
        when (mode) {
            ToolMode.MEASURE -> {
                val out = DoubleArray(2)
                canvasView.screenToWorld(sx, sy, out)
                // 端点/中点捕捉：命中就把测点吸到顶点上，和桌面 CAD 的 OSNAP 一致
                val snap = canvasView.snap(sx, sy, 20f)
                val point = if (snap != null) doubleArrayOf(snap.x, snap.y) else doubleArrayOf(out[0], out[1])
                if (firstPoint == null) {
                    firstPoint = point
                    secondPoint = null
                    firstSnap = snap?.kind
                } else {
                    secondPoint = point
                    secondSnap = snap?.kind
                }
            }

            ToolMode.PICK -> pick = canvasView.pick(sx, sy, 12f)

            ToolMode.NONE -> Unit
        }
        Unit
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cancel),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = name.ifEmpty { stringResource(R.string.unnamed_drawing) },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
                    ),
                    tint = if (isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.more_menu),
                        tint = LeafColors.Ink,
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (darkCanvas) R.string.viewer_canvas_to_light
                                    else R.string.viewer_canvas_to_dark,
                                ),
                            )
                        },
                        onClick = {
                            darkCanvas = !darkCanvas
                            showMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (gridOn) R.string.viewer_grid_on else R.string.viewer_grid_off,
                                ),
                            )
                        },
                        onClick = {
                            gridOn = !gridOn
                            onShowGridChange(gridOn)
                            showMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (showStats) R.string.viewer_stats_hide
                                    else R.string.viewer_stats_show,
                                ),
                            )
                        },
                        onClick = {
                            showStats = !showStats
                            showMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_decimals, decimals)) },
                        onClick = {
                            decimals = if (decimals >= 4) 0 else decimals + 1
                            showMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.viewer_unit,
                                    when (unitLabel) {
                                        " mm" -> stringResource(R.string.viewer_unit_mm)
                                        " m" -> stringResource(R.string.viewer_unit_m)
                                        else -> stringResource(R.string.viewer_unit_drawing)
                                    },
                                ),
                            )
                        },
                        onClick = {
                            unitLabel = when (unitLabel) {
                                "" -> " mm"
                                " mm" -> " m"
                                else -> ""
                            }
                            showMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_pdf)) },
                        enabled = model != null && !exporting,
                        onClick = {
                            showMenu = false
                            exportDrawing(DrawingConvert.Target.PDF)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_png)) },
                        enabled = model != null && !exporting,
                        onClick = {
                            showMenu = false
                            exportDrawing(DrawingConvert.Target.PNG)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_export_hd)) },
                        enabled = model != null && !exporting,
                        onClick = {
                            showMenu = false
                            exportDrawing(DrawingConvert.Target.PNG_HD)
                        },
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> LoadingBlock(stringResource(R.string.viewer_parsing))
                openFailed -> FailureBlock(onRetry)
                model != null -> {
                    AndroidView(factory = { canvasView }, modifier = Modifier.fillMaxSize())

                    // 测量 / 拾取叠层：读取 tick 订阅相机变化；没有内容时整层不挂，省一次全屏合成
                    if (overlayVisible) {
                        Canvas(Modifier.fillMaxSize()) {
                            @Suppress("UNUSED_EXPRESSION") tick
                            val snapshot = canvasView.snapshot()
                            val p1 = firstPoint
                            val p2 = secondPoint
                            if (mode == ToolMode.MEASURE && p1 != null) {
                                fun mark(center: Offset, snapKind: ModouPicker.Snap.Kind?) {
                                    val accent = when (snapKind) {
                                        ModouPicker.Snap.Kind.ENDPOINT -> SNAP_ENDPOINT
                                        ModouPicker.Snap.Kind.MIDPOINT -> SNAP_MIDPOINT
                                        null -> MEASURE_ACCENT
                                    }
                                    when (snapKind) {
                                        // 端点：CAD 传统的方块；中点：三角
                                        ModouPicker.Snap.Kind.ENDPOINT -> {
                                            val half = 4.5.dp.toPx()
                                            drawRect(
                                                color = accent,
                                                topLeft = Offset(center.x - half, center.y - half),
                                                size = androidx.compose.ui.geometry.Size(half * 2, half * 2),
                                                style = Stroke(width = 1.8.dp.toPx()),
                                            )
                                        }

                                        ModouPicker.Snap.Kind.MIDPOINT -> {
                                            val r = 5.5.dp.toPx()
                                            val path = androidx.compose.ui.graphics.Path().apply {
                                                moveTo(center.x, center.y - r)
                                                lineTo(center.x + r, center.y + r * 0.8f)
                                                lineTo(center.x - r, center.y + r * 0.8f)
                                                close()
                                            }
                                            drawPath(path, accent, style = Stroke(width = 1.8.dp.toPx()))
                                        }

                                        null -> {
                                            drawCircle(MEASURE_ACCENT, radius = 5.dp.toPx(), center = center)
                                            drawCircle(Color.White, radius = 2.dp.toPx(), center = center)
                                        }
                                    }
                                }
                                val a = Offset(
                                    ((p1[0] - snapshot.originX) * snapshot.scale).toFloat(),
                                    ((snapshot.originY - p1[1]) * snapshot.scale).toFloat(),
                                )
                                mark(a, firstSnap)
                                if (p2 != null) {
                                    val b = Offset(
                                        ((p2[0] - snapshot.originX) * snapshot.scale).toFloat(),
                                        ((snapshot.originY - p2[1]) * snapshot.scale).toFloat(),
                                    )
                                    mark(b, secondSnap)
                                    drawLine(
                                        color = MEASURE_ACCENT,
                                        start = a,
                                        end = b,
                                        strokeWidth = 1.6.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(
                                            floatArrayOf(8.dp.toPx(), 6.dp.toPx()),
                                        ),
                                    )
                                    val distance = hypot(p2[0] - p1[0], p2[1] - p1[1])
                                    val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                                    drawContext.canvas.nativeCanvas.drawText(
                                        fmt(distance),
                                        mid.x + 10.dp.toPx(),
                                        mid.y - 8.dp.toPx(),
                                        textPaint,
                                    )
                                }
                            }

                            // 拾取高亮：把选中实体的折线描一遍，先画光晕再画实线
                            val hitEntity = pick?.entityIndex ?: -1
                            if (hitEntity >= 0) {
                                val g = model.geometry
                                val off = g.entityOffsets[hitEntity]
                                val n = g.entityCounts[hitEntity]
                                if (n >= 1) {
                                    val path = androidx.compose.ui.graphics.Path()
                                    var i = 0
                                    while (i < n) {
                                        val wx = g.vertices[off + i * 2]
                                        val wy = g.vertices[off + i * 2 + 1]
                                        val px = ((wx - snapshot.originX) * snapshot.scale).toFloat()
                                        val py = ((snapshot.originY - wy) * snapshot.scale).toFloat()
                                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                        i++
                                    }
                                    if (n == 1) {
                                        val px = ((g.vertices[off] - snapshot.originX) * snapshot.scale).toFloat()
                                        val py = ((snapshot.originY - g.vertices[off + 1]) * snapshot.scale).toFloat()
                                        drawCircle(
                                            MEASURE_ACCENT.copy(alpha = 0.9f),
                                            radius = 5.dp.toPx(),
                                            center = Offset(px, py),
                                        )
                                    } else {
                                        drawPath(path, MEASURE_ACCENT.copy(alpha = 0.28f), style = Stroke(width = 9.dp.toPx()))
                                        drawPath(path, MEASURE_ACCENT, style = Stroke(width = 2.2.dp.toPx()))
                                    }
                                }
                            }
                        }
                    }

                    // 导出进行中：右上角提示，完成后 Toast 报文件名
                    if (exporting) {
                        Surface(
                            color = Color(0xCC202830),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                        ) {
                            Text(
                                stringResource(R.string.convert_running),
                                fontSize = 11.sp,
                                color = CHROME_INK,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // 引擎指标（默认关闭，仅排查用）
                    val s = stats
                    if (showStats && s != null) {
                        Surface(
                            color = Color(0xCC202830),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                        ) {
                            Text(
                                stringResource(
                                    R.string.viewer_stats_text,
                                    s.entities,
                                    s.tiles,
                                    s.segments,
                                    s.poolBytes / 1024 / 1024,
                                    s.buildMillis,
                                    (s.readyRatio * 100).toInt(),
                                ),
                                fontSize = 10.sp,
                                color = CHROME_INK,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // 拾取结果：白卡浮层，和首页卡片同一套视觉
                    val hit = pick
                    if (hit != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            shadowElevation = 3.dp,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(top = if (showStats) 96.dp else 10.dp, start = 10.dp, end = 10.dp),
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .background(entityColor(model, hit.entityIndex), CircleShape),
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        stringResource(
                                            R.string.viewer_pick_title,
                                            entityLabel(hit.type),
                                            layerName(model, hit.layerIndex),
                                        ),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    stringResource(
                                        R.string.viewer_pick_detail,
                                        fmt(hit.length.toDouble()),
                                        hit.vertexCount,
                                        stringResource(R.string.viewer_tap_blank_hint),
                                    ),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 底部工具条：白卡浮层 + 青色激活态；图层面板打开时收起
                    if (!showLayers) {
                        ViewerToolBar(
                            mode = mode,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 16.dp),
                            onFit = { canvasView.fitToView() },
                            onMeasure = {
                                mode = if (mode == ToolMode.MEASURE) ToolMode.NONE else ToolMode.MEASURE
                            },
                            onPick = {
                                mode = if (mode == ToolMode.PICK) ToolMode.NONE else ToolMode.PICK
                            },
                            onText = { showSearch = true },
                            onLayers = { showLayers = true },
                        )
                    }

                    if (showLayers) {
                        // 遮罩：点空白处收起面板（比只能点"关闭"更符合看图 App 的手感）
                        Box(
                            Modifier
                                .matchParentSize()
                                .background(Color(0x66000000))
                                .clickable(interactionSource = null, indication = null) { showLayers = false },
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                        ) {
                            LayerPanel(
                                layers = model.layers,
                                hiddenLayers = hiddenLayers,
                                entityCounts = layerEntityCounts(model),
                                swatch = { layer ->
                                    Color(AciPalette.of(layer.colorIndex, whiteCanvas = !darkCanvas))
                                },
                                onToggle = { index, visible ->
                                    hiddenLayers = if (visible) hiddenLayers - index else hiddenLayers + index
                                },
                                onClose = { showLayers = false },
                                modifier = Modifier
                                    .navigationBarsPadding()
                                    .padding(bottom = 12.dp),
                            )
                        }
                    }

                    // 文字查找：输入关键词列出匹配文字，点击定位到该文字
                    if (showSearch) {
                        ViewerTextSearchSheet(
                            model = model,
                            layerName = { idx -> model.layers.getOrNull(idx)?.name ?: "L$idx" },
                            onPick = { t ->
                                val targetScale = if (t.height > 0f && t.height.isFinite()) {
                                    24.0 / t.height
                                } else {
                                    null
                                }
                                canvasView.focusOn(t.insertX.toDouble(), t.insertY.toDouble(), targetScale)
                                showSearch = false
                            },
                            onDismiss = { showSearch = false },
                        )
                    }
                }

                else -> LoadingBlock(stringResource(R.string.viewer_preparing))
            }
        }
    }
}
@Composable
private fun ViewerToolBar(
    mode: ToolMode,
    onFit: () -> Unit,
    onMeasure: () -> Unit,
    onPick: () -> Unit,
    onText: () -> Unit,
    onLayers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 8.dp,
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolButton(stringResource(R.string.viewer_tool_fit), Icons.Rounded.Fullscreen, false, onFit)
            ToolButton(
                stringResource(R.string.viewer_tool_measure),
                Icons.Rounded.Straighten,
                mode == ToolMode.MEASURE,
                onMeasure,
            )
            ToolButton(
                stringResource(R.string.viewer_tool_pick),
                Icons.Rounded.TouchApp,
                mode == ToolMode.PICK,
                onPick,
            )
            ToolButton(
                stringResource(R.string.viewer_tool_text),
                Icons.Rounded.Search,
                false,
                onText,
            )
            ToolButton(stringResource(R.string.viewer_tool_layers), Icons.Rounded.Layers, false, onLayers)
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.sp,
            color = tint,
        )
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerTextSearchSheet(
    model: DrawingModel,
    layerName: (Int) -> String,
    onPick: (TextEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TextEntity>>(emptyList()) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(120)
        results = withContext(Dispatchers.Default) {
            model.geometry.textEntities.asSequence()
                .filter { it.content.contains(q, ignoreCase = true) }
                .take(200)
                .toList()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        ) {
            Text(
                stringResource(R.string.viewer_search_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.viewer_search_hint)) },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (query.isNotBlank()) {
                Text(
                    pluralStringResource(R.plurals.viewer_search_count, results.size, results.size),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            if (query.isNotBlank() && results.isEmpty()) {
                Text(
                    stringResource(R.string.viewer_search_empty),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.viewer_search_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (results.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(results) { t ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(t) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                t.content.ifBlank { "—" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(
                                    R.string.viewer_search_layer,
                                    layerName(t.layerIndex),
                                ),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingBlock(text: String) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FailureBlock(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.open_failed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.open_failed_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.clickable { onRetry() },
        ) {
            Text(
                stringResource(R.string.action_retry),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun layerName(model: DrawingModel, index: Int): String =
    model.layers.getOrNull(index)?.name ?: "L$index"

/** 实体自身颜色（BYLAYER 时退回图层色）。 */
private fun entityColor(model: DrawingModel, entity: Int): Color {
    val g = model.geometry
    val aci = if (entity in 0 until g.entityCount) g.colorIndices[entity] else 256
    return if (aci <= 0 || aci >= 256) {
        val layer = model.layers.getOrNull(g.layerIds[entity])?.colorIndex ?: 7
        Color(AciPalette.of(layer, false))
    } else {
        Color(AciPalette.of(aci, false))
    }
}

/** 每个图层挂了多少实体（图层面板右侧的数字）。 */
private fun layerEntityCounts(model: DrawingModel): IntArray {
    val counts = IntArray(model.layers.size)
    val ids = model.geometry.layerIds
    for (i in 0 until model.geometry.entityCount) {
        val layer = ids[i]
        if (layer in counts.indices) counts[layer]++
    }
    return counts
}

/** 实体类型名：统一走资源，和经典查看器的命名保持一致。 */
@Composable
private fun entityLabel(type: com.yangshengzhou.moline.core.EntityType): String = stringResource(
    when (type) {
        com.yangshengzhou.moline.core.EntityType.LINE -> R.string.entity_line
        com.yangshengzhou.moline.core.EntityType.LWPOLYLINE -> R.string.entity_polyline
        com.yangshengzhou.moline.core.EntityType.POLYLINE -> R.string.entity_polyline
        com.yangshengzhou.moline.core.EntityType.CIRCLE -> R.string.entity_circle
        com.yangshengzhou.moline.core.EntityType.ARC -> R.string.entity_arc
        com.yangshengzhou.moline.core.EntityType.TEXT -> R.string.entity_text
        com.yangshengzhou.moline.core.EntityType.MTEXT -> R.string.entity_mtext
        com.yangshengzhou.moline.core.EntityType.INSERT -> R.string.entity_insert
        com.yangshengzhou.moline.core.EntityType.ELLIPSE -> R.string.entity_ellipse
        com.yangshengzhou.moline.core.EntityType.SPLINE -> R.string.entity_spline
        com.yangshengzhou.moline.core.EntityType.SOLID -> R.string.entity_solid
        com.yangshengzhou.moline.core.EntityType.POINT -> R.string.entity_point
        com.yangshengzhou.moline.core.EntityType.HATCH -> R.string.entity_hatch
        else -> R.string.entity_unknown
    },
)

/** 长度格式化：图纸单位，保留 decimals 位小数并去掉尾随 0（整数部分不动）。 */
private fun formatLength(value: Double, decimals: Int = 3): String {
    if (!value.isFinite()) return "—"
    val text = String.format(Locale.US, "%.${decimals}f", value)
    return if (decimals == 0) text else text.trimEnd('0').trimEnd('.')
}




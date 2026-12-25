package com.yangshengzhou.moline.ui.screen

import android.graphics.Bitmap
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SquareFoot
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.core.BomExtractor
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.HitTester
import com.yangshengzhou.moline.core.TextEntity
import com.yangshengzhou.moline.engine.Annotation
import com.yangshengzhou.moline.engine.AnnotationLayer
import com.yangshengzhou.moline.engine.CadSurfaceView
import com.yangshengzhou.moline.engine.ExportRenderer
import com.yangshengzhou.moline.engine.MeasureMath
import com.yangshengzhou.moline.engine.MeasureOverlay
import com.yangshengzhou.moline.engine.MeasureRecord
import com.yangshengzhou.moline.engine.MeasureUnit
import com.yangshengzhou.moline.engine.PaperExporter
import com.yangshengzhou.moline.engine.PdfExporter
import com.yangshengzhou.moline.engine.ReportExporter
import com.yangshengzhou.moline.ui.LayerPanel
import com.yangshengzhou.moline.ui.LeafStarYellow
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.theme.LeafRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/** 批注工具：圈选 / 箭头 / 文字；NONE 为未选工具（仅浏览批注，不响应绘制手势）。 */
private enum class AnnotateTool { NONE, CIRCLE, ARROW, TEXT }

/** 对象捕捉屏幕容差（px）：点击附近该范围内有端点/中点/交点/圆心时吸附。 */
private const val SNAP_TOLERANCE_PX = 16f
/** 连续测量 / 面积闭合判定的屏幕容差（px）：点击靠近首点即视为闭合。 */
private const val CLOSE_TOLERANCE_PX = 14f

/** 快速模式阈值：实体数 / 顶点数 / 内存占用率，任一超过即开启。 */
private const val FAST_ENTITY_LIMIT = 120_000
private const val FAST_VERTEX_LIMIT = 1_500_000
private const val FAST_MEMORY_RATIO = 0.85

/** 纸张出图 PNG 默认分辨率（dpi）。 */
private const val PLOT_DPI = 200

/** 大图纸 / 内存水位判定：超过阈值即启用快速模式（上层据此显示提示胶囊）。 */
private fun detectFastMode(m: DrawingModel): Boolean {
    if (m.entityCount > FAST_ENTITY_LIMIT) return true
    if (m.geometry.vertices.size > FAST_VERTEX_LIMIT) return true
    val rt = Runtime.getRuntime()
    val used = rt.totalMemory() - rt.freeMemory()
    return used > rt.maxMemory() * FAST_MEMORY_RATIO
}
/**
 * 图纸查看页（ADR-034 重构）：顶栏与其他页统一（flat 融入灰底，返回 + 文件名 + 收藏 + 溢出菜单），
 * 底部单条工具栏承载全部查看操作（适应屏幕/图层/测量/属性/批注），
 * 测量/批注进行中工具栏切换为对应操作条；加载中不设「取消」按钮，左滑返回即取消。
 * 支持模型空间与 PaperSpace 布局页签切换、图纸内文字搜索定位。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    modifier: Modifier = Modifier,
    model: DrawingModel?,
    loading: Boolean,
    loadProgress: Int,
    openFailed: Boolean,
    /** 解析失败诊断信息（失败环节与原始错误，可复制反馈）。 */
    parseDiag: String?,
    currentName: String?,
    isFavorite: Boolean,
    measureUnit: MeasureUnit,
    exportFactor: Int,
    /** 导出倍率选择后回传并持久化（设置页共享同一值）。 */
    onExportFactorChange: (Int) -> Unit = {},
    /** 深色画布网格显示开关。 */
    showGrid: Boolean,
    /** 线宽渲染开关：按图纸线宽 / 统一细线。 */
    lineWidths: Boolean,
    /** 文字显示倍率（1x/1.4x/1.8x）。 */
    textScale: Float,
    /** 字体替换解析器：按 STYLE 原始字体名返回目标 Typeface；未命中回退兜底字体。 */
    fontResolver: ((String) -> android.graphics.Typeface?)? = null,
    /** 无字体命中时的兜底字体（打包字体，不用系统字族）。 */
    fallbackTypeface: android.graphics.Typeface? = null,
    /** 测量结果小数位数（0~2）。 */
    measureDecimals: Int,
    /** 对象捕捉开关：吸附端点 / 中点 / 交点 / 圆心。 */
    snapEnabled: Boolean = true,
    onSnapEnabledChange: (Boolean) -> Unit = {},
    /** 图纸对比：第二张图纸（可空）与名称。 */
    compareModel: DrawingModel? = null,
    compareName: String? = null,
    compareEnabled: Boolean = false,
    onComparePick: () -> Unit = {},
    onCompareToggle: (Boolean) -> Unit = {},
    onCompareClear: () -> Unit = {},
    /** 上次查看位置 [centerX, centerY, scale]（同一图纸重开时恢复）；null = 适配全图。 */
    savedViewState: FloatArray? = null,
    /** 手势结束后持久化查看位置（centerX, centerY, scale）。 */
    onSaveViewState: (Float, Float, Float) -> Unit = { _, _, _ -> },
    /** 上次保存的图层显隐状态（重开图纸恢复）。 */
    savedHiddenLayers: Set<Int> = emptySet(),
    /** 图层显隐变化（持久化图层状态记忆）。 */
    onHiddenLayersChange: (Set<Int>) -> Unit = {},
    /** 各图层实体数量（图层面板展示，下标 = 图层序号）。 */
    layerCounts: IntArray = IntArray(0),
    /** 加载某空间的批注（layoutIndex：0 = 模型空间）。 */
    onLoadAnnotations: (Int) -> List<Annotation> = { emptyList() },
    /** 保存某空间的批注（每次提交/撤销/清除后调用）。 */
    onSaveAnnotations: (Int, List<Annotation>) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleFavorite: () -> Unit,
    onExport: (Bitmap) -> Unit,
    onExportPdf: (ByteArray) -> Unit,
    /** BOM（块属性明细表）CSV 文本导出。 */
    onExportCsv: (String) -> Unit,
    /** 测量报告 PDF 字节导出。 */
    onExportReportPdf: (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val surfaceView = remember { CadSurfaceView(context) }
    val overlay = remember { MeasureOverlay() }
    val annotationLayer = remember { AnnotationLayer() }
    var hiddenLayers by remember { mutableStateOf(setOf<Int>()) }
    var showLayers by remember { mutableStateOf(false) }
    var measureMode by remember { mutableStateOf(MeasureOverlay.Mode.NONE) }
    var showInfo by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<HitTester.PickResult?>(null) }
    // 实时缩放百分比（相对适应屏幕基准），渲染线程回调
    var zoomPercent by remember { mutableIntStateOf(100) }
    // 快速模式：大图纸 / 内存吃紧时自动开启（上层据此显示提示胶囊）
    var fastMode by remember { mutableStateOf(false) }
    // 布局页签：0 = 模型空间，1..n = PaperSpace 布局
    var layoutIndex by remember { mutableIntStateOf(0) }
    // 批注模式与绘制状态
    var annotateActive by remember { mutableStateOf(false) }
    var annotateTool by remember { mutableStateOf(AnnotateTool.NONE) }
    var showAnnotateClear by remember { mutableStateOf(false) }
    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var annotateTextInput by remember { mutableStateOf("") }
    // 文字搜索
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    // 测量工具选择浮层
    var showMeasureTools by remember { mutableStateOf(false) }
    // 纸张出图
    var showPlot by remember { mutableStateOf(false) }
    var plotPaper by remember { mutableStateOf(PaperExporter.PaperSize.A4) }
    var plotScale by remember { mutableIntStateOf(100) }
    var plotLandscape by remember { mutableStateOf(false) }
    // 块属性 BOM（属性明细表）
    var showBom by remember { mutableStateOf(false) }
    // 测量报告：已完成测量的会话记录 + 浮层
    val measureLog = remember { mutableStateListOf<MeasureRecord>() }
    var showReport by remember { mutableStateOf(false) }
    val reportTitle = stringResource(R.string.report_title)
    val measureTypeNames = mapOf(
        MeasureOverlay.Mode.LENGTH to stringResource(R.string.measure_tool_length),
        MeasureOverlay.Mode.POLYLINE to stringResource(R.string.measure_tool_polyline),
        MeasureOverlay.Mode.AREA to stringResource(R.string.measure_tool_area),
        MeasureOverlay.Mode.DISTANCE to stringResource(R.string.measure_tool_distance),
        MeasureOverlay.Mode.DIAMETER to stringResource(R.string.measure_tool_diameter),
    )
    // 绘制中的手势起点（屏幕坐标）
    var drawStart by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    // 当前生效模型：模型空间或布局页（布局与宿主共享图层/块/线型表）
    // 布局页模型按 (图纸, 页签) 缓存：DrawingModel 未重写 equals，
    // 若每次重组都 toModel 生成新实例，会让 setModel 反复重建 R-tree 并重置视图。
    val activeModel: DrawingModel? = remember(model, layoutIndex) {
        when {
            model == null -> null
            layoutIndex == 0 -> model
            else -> model.layouts.getOrNull(layoutIndex - 1)?.toModel(model)
        }
    }
    val layoutNames: List<String> = model?.layouts?.map { it.name } ?: emptyList()

    // 渲染选项：网格 / 线宽 / 文字倍率，变化时下一帧生效
    LaunchedEffect(showGrid, lineWidths, textScale) {
        surfaceView.setDrawOptions(showGrid, lineWidths, textScale)
    }
    LaunchedEffect(fontResolver) {
        surfaceView.setFontResolver(fontResolver)
    }
    LaunchedEffect(fallbackTypeface) {
        surfaceView.setFallbackTypeface(fallbackTypeface)
    }

    LaunchedEffect(surfaceView) {
        surfaceView.onZoomChanged = { percent -> zoomPercent = percent }
    }

    fun exportAt(factor: Int) {
        val m = activeModel ?: return
        val vm = surfaceView.viewMatrixSnapshot()
        val hidden = hiddenLayers
        val annotations = annotationLayer
        scope.launch(Dispatchers.Default) {
            val bitmap = ExportRenderer.render(
                vm.viewWidth.toInt(),
                vm.viewHeight.toInt(),
                factor,
                m,
                vm,
                hidden,
                annotations,
                fontResolver,
                fallbackTypeface,
                textScale,
            )
            if (bitmap != null) withContext(Dispatchers.Main) { onExport(bitmap) }
        }
    }

    fun exportPdf() {
        val m = activeModel ?: return
        val hidden = hiddenLayers
        val annotations = annotationLayer
        scope.launch(Dispatchers.Default) {
            val bytes = PdfExporter.export(
                m, hidden, annotations = annotations,
                fontResolver = fontResolver, fallbackTypeface = fallbackTypeface,
                textScaleFactor = textScale,
            )
            if (bytes != null) withContext(Dispatchers.Main) { onExportPdf(bytes) }
        }
    }

    /** 纸张出图 PNG：以当前视图中心为纸面中心，按 1:N 比例栅格渲染。 */
    fun exportPlotPng() {
        val m = activeModel ?: return
        val c = surfaceView.centerWorld()
        val paper = plotPaper
        val scale = plotScale
        val landscape = plotLandscape
        val hidden = hiddenLayers
        val annotations = annotationLayer
        scope.launch(Dispatchers.Default) {
            val bitmap = PaperExporter.renderPng(
                m, paper, scale, PLOT_DPI, c[0], c[1], hidden, annotations, landscape,
                fontResolver = fontResolver, fallbackTypeface = fallbackTypeface,
            )
            if (bitmap != null) withContext(Dispatchers.Main) { onExport(bitmap) }
        }
    }

    /** 纸张出图 PDF：矢量无损，页面尺寸 = 选定纸张。 */
    fun exportPlotPdf() {
        val m = activeModel ?: return
        val c = surfaceView.centerWorld()
        val paper = plotPaper
        val scale = plotScale
        val landscape = plotLandscape
        val hidden = hiddenLayers
        val annotations = annotationLayer
        scope.launch(Dispatchers.Default) {
            val bytes = PaperExporter.exportPdf(
                m, paper, scale, c[0], c[1], hidden, annotations, landscape,
                fontResolver = fontResolver, fallbackTypeface = fallbackTypeface,
            )
            if (bytes != null) withContext(Dispatchers.Main) { onExportPdf(bytes) }
        }
    }

    /** BOM CSV：从整图块引用提取属性，纯本地计算后交上层写文件。 */
    fun exportBomCsv() {
        val m = model ?: return
        scope.launch(Dispatchers.Default) {
            val csv = BomExtractor.toCsv(m)
            if (csv.isNotEmpty()) withContext(Dispatchers.Main) { onExportCsv(csv) }
        }
    }

    /** 测量报告：整图墨线页 + 记录页，导出失败提示（ADR-019）。 */
    fun exportReport() {
        val m = model ?: return
        scope.launch(Dispatchers.Default) {
            val bytes = ReportExporter.export(
                m,
                measureLog.toList(),
                reportTitle,
                hiddenLayers,
                annotationLayer,
                fontResolver = fontResolver,
                fallbackTypeface = fallbackTypeface,
            )
            if (bytes == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
                }
            } else {
                withContext(Dispatchers.Main) { onExportReportPdf(bytes) }
            }
        }
    }

    /** 屏幕点击 → 世界坐标，按开关应用对象捕捉；捕捉候选写回覆盖层供渲染。 */
    fun snapWorld(sx: Float, sy: Float): FloatArray {
        val raw = surfaceView.screenToWorld(sx, sy)
        if (!snapEnabled) {
            // 关闭时清除残留捕捉标记，下一帧生效
            if (overlay.snap != null) {
                overlay.snap = null
                surfaceView.setMeasureOverlay(overlay)
            }
            return raw.copyOf(2)
        }
        val s = surfaceView.snapToEntity(sx, sy, SNAP_TOLERANCE_PX)
        overlay.snap = s
        return if (s != null) floatArrayOf(s.x, s.y) else raw.copyOf(2)
    }

    fun computeLabel(): String? = when (measureMode) {
        MeasureOverlay.Mode.LENGTH ->
            if (overlay.points.size >= 4) {
                context.getString(
                    R.string.measure_result_length,
                    MeasureMath.formatUnit(MeasureMath.length(overlay.points), measureUnit, decimals = measureDecimals),
                )
            } else null
        MeasureOverlay.Mode.POLYLINE -> {
            if (overlay.points.size < 4) {
                null
            } else if (overlay.closed) {
                context.getString(
                    R.string.measure_result_perimeter,
                    MeasureMath.formatUnit(
                        MeasureMath.polylineLength(overlay.points, true),
                        measureUnit,
                        decimals = measureDecimals,
                    ),
                )
            } else {
                context.getString(
                    R.string.measure_result_polyline,
                    MeasureMath.formatUnit(
                        MeasureMath.polylineLength(overlay.points, false),
                        measureUnit,
                        decimals = measureDecimals,
                    ),
                )
            }
        }
        MeasureOverlay.Mode.AREA -> {
            if (overlay.points.size < 4) {
                null
            } else {
                val area = MeasureMath.formatArea(
                    MeasureMath.polygonArea(overlay.points),
                    measureUnit,
                    decimals = measureDecimals,
                )
                if (overlay.closed && overlay.points.size >= 6) {
                    context.getString(
                        R.string.measure_result_area_perimeter,
                        area,
                        MeasureMath.formatUnit(
                            MeasureMath.polylineLength(overlay.points, true),
                            measureUnit,
                            decimals = measureDecimals,
                        ),
                    )
                } else {
                    context.getString(R.string.measure_result_area, area)
                }
            }
        }
        else -> null
    }

    fun startMeasure(mode: MeasureOverlay.Mode) {
        measureMode = mode
        overlay.mode = mode
        overlay.clear()
        surfaceView.setMeasureOverlay(overlay)
    }

    fun stopMeasure() {
        // 结束测量前把已完成的结果记入报告（检查不记）。
        val mode = measureMode
        if (mode != MeasureOverlay.Mode.NONE && mode != MeasureOverlay.Mode.INSPECT) {
            val label = overlay.label
            if (label != null && (overlay.points.size >= 4 || overlay.selection >= 0)) {
                measureLog.add(MeasureRecord(measureTypeNames[mode].orEmpty(), label))
            }
        }
        measureMode = MeasureOverlay.Mode.NONE
        overlay.mode = MeasureOverlay.Mode.NONE
        overlay.clear()
        surfaceView.setMeasureOverlay(overlay)
    }

    fun clearMeasure() {
        overlay.clear()
        surfaceView.setMeasureOverlay(overlay)
    }

    /** 追加一个世界坐标取点并刷新标签。 */
    fun appendWorldPoint(w: FloatArray) {
        val next = overlay.points.copyOf(overlay.points.size + 2)
        next[next.size - 2] = w[0]
        next[next.size - 1] = w[1]
        overlay.points = next
        overlay.label = computeLabel()
        surfaceView.setMeasureOverlay(overlay)
    }

    /** 点到线距离：先点参考点，再点目标实体，显示参考点到实体的最短（垂直）距离。 */
    fun handleDistanceTap(sx: Float, sy: Float) {
        val w = snapWorld(sx, sy)
        if (!overlay.hasReference) {
            overlay.hasReference = true
            overlay.referenceX = w[0]
            overlay.referenceY = w[1]
            overlay.selection = -1
            overlay.label = context.getString(R.string.measure_hint_distance_target)
            surfaceView.setMeasureOverlay(overlay)
            return
        }
        val g = activeModel?.geometry ?: return
        val hit = surfaceView.pickWorldEntity(w[0], w[1], SNAP_TOLERANCE_PX) ?: run {
            overlay.label = context.getString(R.string.measure_distance_invalid)
            surfaceView.setMeasureOverlay(overlay)
            return
        }
        val d = MeasureMath.distanceToEntity(g, hit.entityIndex, overlay.referenceX, overlay.referenceY)
        overlay.selection = hit.entityIndex
        overlay.targetX = d.x
        overlay.targetY = d.y
        overlay.label = context.getString(
            R.string.measure_result_distance,
            MeasureMath.formatUnit(d.distance, measureUnit, decimals = measureDecimals),
        )
        surfaceView.setMeasureOverlay(overlay)
    }

    fun addPoint(sx: Float, sy: Float) {
        when (measureMode) {
            MeasureOverlay.Mode.LENGTH -> {
                // 两点单次测量：取满 2 点后忽略后续点击
                if (overlay.lengthComplete) return
                appendWorldPoint(snapWorld(sx, sy))
            }
            MeasureOverlay.Mode.POLYLINE, MeasureOverlay.Mode.AREA -> {
                if (overlay.closed) return
                val w = snapWorld(sx, sy)
                val pts = overlay.points
                // 已至少 3 点且点击靠近首点：闭合，输出周长 / 面积
                if (pts.size >= 6) {
                    val dx = w[0] - pts[0]
                    val dy = w[1] - pts[1]
                    val scale = max(surfaceView.viewMatrixSnapshot().scale, 1e-6f)
                    if (kotlin.math.hypot(dx, dy) * scale <= CLOSE_TOLERANCE_PX) {
                        overlay.closed = true
                        overlay.label = computeLabel()
                        surfaceView.setMeasureOverlay(overlay)
                        return
                    }
                }
                appendWorldPoint(w)
            }
            MeasureOverlay.Mode.DISTANCE -> handleDistanceTap(sx, sy)
            else -> Unit
        }
    }

    fun undoPoint() {
        when (measureMode) {
            MeasureOverlay.Mode.DISTANCE -> {
                if (overlay.selection >= 0) {
                    overlay.selection = -1
                    overlay.targetX = 0f
                    overlay.targetY = 0f
                    overlay.label = computeLabel()
                } else if (overlay.hasReference) {
                    overlay.hasReference = false
                    overlay.label = null
                }
                surfaceView.setMeasureOverlay(overlay)
            }
            MeasureOverlay.Mode.POLYLINE, MeasureOverlay.Mode.AREA -> {
                if (overlay.closed) {
                    overlay.closed = false
                } else {
                    val pts = overlay.points
                    if (pts.size < 4) {
                        overlay.clear()
                        surfaceView.setMeasureOverlay(overlay)
                        return
                    }
                    overlay.points = pts.copyOf(pts.size - 2)
                }
                overlay.label = computeLabel()
                surfaceView.setMeasureOverlay(overlay)
            }
            else -> {
                val pts = overlay.points
                if (pts.size < 4) return
                overlay.points = pts.copyOf(pts.size - 2)
                overlay.label = computeLabel()
                surfaceView.setMeasureOverlay(overlay)
            }
        }
    }

    /**
     * 直径测量：点击拾取圆形对象（圆/椭圆），自动识别并显示直径；
     * 点到非圆形对象或空白处时给出提示，不残留选中态。
     */
    fun pickDiameter(sx: Float, sy: Float) {
        val hit = surfaceView.pickEntity(sx, sy, 16f)
        val dia = MeasureMath.diameter(activeModel?.geometry, hit?.entityIndex ?: -1)
        if (hit != null && dia > 0f) {
            overlay.selection = hit.entityIndex
            overlay.label = context.getString(
                R.string.measure_result_diameter,
                MeasureMath.formatUnit(dia, measureUnit, decimals = measureDecimals),
            )
        } else {
            overlay.selection = -1
            overlay.label = context.getString(R.string.measure_diameter_invalid)
        }
        surfaceView.setMeasureOverlay(overlay)
    }

    fun inspectAt(sx: Float, sy: Float) {
        val hit = surfaceView.pickEntity(sx, sy, 16f)
        overlay.selection = hit?.entityIndex ?: -1
        overlay.label = null
        pick = hit
        surfaceView.setMeasureOverlay(overlay)
    }

    // ---- 批注绘制 ----

    fun commitPreview() {
        val a = annotationLayer.preview ?: return
        annotationLayer.preview = null
        annotationLayer.items = annotationLayer.items + a
        surfaceView.setAnnotations(annotationLayer)
        onSaveAnnotations(layoutIndex, annotationLayer.items)
    }

    fun clearAnnotatePreview() {
        annotationLayer.preview = null
        surfaceView.setAnnotations(annotationLayer)
    }

    fun undoAnnotation() {
        val items = annotationLayer.items
        if (items.isEmpty()) return
        annotationLayer.items = items.dropLast(1)
        surfaceView.setAnnotations(annotationLayer)
        onSaveAnnotations(layoutIndex, annotationLayer.items)
    }

    fun clearAllAnnotations() {
        annotationLayer.items = emptyList()
        annotationLayer.preview = null
        surfaceView.setAnnotations(annotationLayer)
        onSaveAnnotations(layoutIndex, annotationLayer.items)
    }

    /** 批注文字字高：以放置时的屏幕字号（16px）换算世界单位，缩放后随图纸等比。 */
    fun textWorldHeight(): Float = 16f / max(surfaceView.viewMatrixSnapshot().scale, 1e-6f)

    fun handleCapture(sx: Float, sy: Float, action: Int) {
        when (annotateTool) {
            AnnotateTool.CIRCLE, AnnotateTool.ARROW -> {
                when (action) {
                    0 -> {
                        drawStart = sx to sy
                        clearAnnotatePreview()
                    }
                    1 -> {
                        val s = drawStart ?: return
                        val p1 = surfaceView.screenToWorld(s.first, s.second).copyOf(2)
                        val p2 = surfaceView.screenToWorld(sx, sy).copyOf(2)
                        annotationLayer.preview = if (annotateTool == AnnotateTool.CIRCLE) {
                            Annotation(
                                Annotation.TYPE_CIRCLE,
                                floatArrayOf(
                                    (p1[0] + p2[0]) / 2f, (p1[1] + p2[1]) / 2f,
                                    abs(p2[0] - p1[0]) / 2f, abs(p2[1] - p1[1]) / 2f,
                                ),
                            )
                        } else {
                            Annotation(Annotation.TYPE_ARROW, floatArrayOf(p1[0], p1[1], p2[0], p2[1]))
                        }
                        surfaceView.setAnnotations(annotationLayer)
                    }
                    2 -> {
                        drawStart = null
                        commitPreview()
                    }
                }
            }
            AnnotateTool.TEXT -> if (action == 2) {
                val w = surfaceView.screenToWorld(sx, sy).copyOf(2)
                pendingTextPos = w[0] to w[1]
                annotateTextInput = ""
            }
            AnnotateTool.NONE -> Unit
        }
    }

    fun commitTextAnnotation() {
        val pos = pendingTextPos ?: return
        val content = annotateTextInput.trim()
        pendingTextPos = null
        if (content.isEmpty()) return
        annotationLayer.items = annotationLayer.items + Annotation(
            Annotation.TYPE_TEXT,
            floatArrayOf(pos.first, pos.second),
            content,
            textWorldHeight(),
        )
        surfaceView.setAnnotations(annotationLayer)
        onSaveAnnotations(layoutIndex, annotationLayer.items)
    }

    // ---- 模型 / 布局加载 ----

    // 首次进入模型空间时恢复查看位置与图层状态；布局切换时保持图层状态并适配全图
    var loadedModel by remember { mutableStateOf<DrawingModel?>(null) }

    LaunchedEffect(activeModel) {
        val am = activeModel ?: return@LaunchedEffect
        stopMeasure()
        pick = null
        showLayers = false
        showSearch = false
        showMeasureTools = false
        searchQuery = ""
        surfaceView.setSearchHighlight(null)
        if (loadedModel != model) {
            // 新图纸进入：恢复上次查看位置与图层显隐（过滤失效序号）
            loadedModel = model
            surfaceView.setModel(am, savedViewState)
            hiddenLayers = savedHiddenLayers.filter { it < am.layers.size }.toSet()
        } else {
            // 布局页签切换：图层表共享，保持显隐状态，重新适配全图
            surfaceView.setModel(am)
        }
        fastMode = detectFastMode(am)
        surfaceView.setFastMode(fastMode)
        annotationLayer.items = onLoadAnnotations(layoutIndex)
        annotationLayer.preview = null
        surfaceView.setAnnotations(annotationLayer)
    }

    // 图纸对比：第二张图纸按包围盒中心对齐后以强调色叠加；未开启 / 无对比图时清除
    LaunchedEffect(compareModel, compareEnabled, model) {
        val cm = compareModel
        val main = model
        if (cm != null && compareEnabled && main != null) {
            val mb = main.bounds
            val cb = cm.bounds
            val offX = (mb.minX + mb.maxX) / 2f - (cb.minX + cb.maxX) / 2f
            val offY = (mb.minY + mb.maxY) / 2f - (cb.minY + cb.maxY) / 2f
            surfaceView.setCompare(cm, offX, offY)
        } else {
            surfaceView.clearCompare()
        }
    }

    // 手势（拖动/捏合/惯性）结束后记录查看位置，重开同一图纸时恢复；
    // lambda 用 rememberUpdatedState 拿最新 model，避免闭包捕获首帧 null
    val modelForSave by rememberUpdatedState(activeModel)
    // 仅模型空间保存视图；布局页视图不应覆盖模型空间位置
    val layoutForSave by rememberUpdatedState(layoutIndex)
    LaunchedEffect(surfaceView) {
        surfaceView.onGestureEnd = {
            if (modelForSave != null && layoutForSave == 0) {
                val c = surfaceView.centerWorld()
                onSaveViewState(c[0], c[1], surfaceView.viewMatrixSnapshot().scale)
            }
        }
    }

    LaunchedEffect(hiddenLayers) {
        surfaceView.setLayerFilter(hiddenLayers)
        onHiddenLayersChange(hiddenLayers)
    }

    // 搜索：过滤当前空间的文字实体并高亮定位
    val searchResults: List<TextEntity> = remember(activeModel, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            emptyList()
        } else {
            activeModel?.geometry?.textEntities
                ?.asSequence()
                ?.filter { it.content.contains(q, ignoreCase = true) }
                ?.take(100)
                ?.toList()
                ?: emptyList()
        }
    }

    fun locateText(t: TextEntity) {
        surfaceView.centerOn(t.insertX, t.insertY)
        // 高亮框宽度按文字内容长度估算（字宽 ≈ 0.6 × 字高）
        val lines = t.content.split('\n')
        val maxLen = max(lines.maxOf { it.length }, 1)
        val w = t.height * 0.6f * maxLen * max(t.widthFactor, 0.5f)
        val h = t.height * (1.66f * lines.size)
        surfaceView.setSearchHighlight(floatArrayOf(t.insertX, t.insertY, t.insertX + w, t.insertY + h))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶栏与其他页统一（ADR-034）：flat 融入灰底，低频操作收进溢出菜单
        LeafTopBar(
            title = currentName ?: stringResource(R.string.app_name),
            flat = true,
            modifier = Modifier.statusBarsPadding(),
            navigation = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            },
        ) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
                    ),
                    tint = if (isFavorite) {
                        LeafStarYellow
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.more_menu),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_search_text)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showSearch = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_plot)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Print,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showPlot = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_export_png)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showExport = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_export_pdf)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            exportPdf()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_report)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showReport = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_bom)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.TableChart,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showBom = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.file_info)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            showInfo = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_compare)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Compare,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onComparePick()
                        },
                    )
                    if (compareModel != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (compareEnabled) R.string.compare_hide else R.string.compare_show,
                                    ),
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Compare,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onCompareToggle(!compareEnabled)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.compare_clear)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onCompareClear()
                            },
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            AndroidView(
                factory = { surfaceView },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.setMeasureOverlay(overlay)
                    // 批注工具选中时接管触摸（绘制手势），否则恢复平移/缩放
                    view.annotationCapture = if (annotateActive && annotateTool != AnnotateTool.NONE) {
                        { x, y, action -> handleCapture(x, y, action) }
                    } else {
                        null
                    }
                    // 仅在测量/属性模式下响应点击；普通看图点击不产生任何标记（修复白点残留）
                    view.onTap = { x, y ->
                        when (measureMode) {
                            MeasureOverlay.Mode.LENGTH,
                            MeasureOverlay.Mode.POLYLINE,
                            MeasureOverlay.Mode.AREA,
                            MeasureOverlay.Mode.DISTANCE,
                            -> addPoint(x, y)
                            MeasureOverlay.Mode.DIAMETER -> pickDiameter(x, y)
                            MeasureOverlay.Mode.INSPECT -> inspectAt(x, y)
                            MeasureOverlay.Mode.NONE -> Unit
                        }
                    }
                },
            )

            if (loading) {
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 3.dp,
                        )
                        Text(
                            text = stringResource(R.string.loading_percent, loadProgress),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        // 无「取消」按钮：左滑返回 / 顶栏返回即取消本次打开（宿主统一处理）
                        Text(
                            text = stringResource(R.string.loading_cancel_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            if (!loading && model == null) {
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.open_failed),
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = stringResource(
                                when {
                                    parseDiag?.contains("unsupported", ignoreCase = true) == true ->
                                        R.string.open_failed_unsupported
                                    parseDiag?.contains("copy", ignoreCase = true) == true ->
                                        R.string.open_failed_read
                                    parseDiag != null -> R.string.open_failed_parse
                                    else -> R.string.open_failed_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (!parseDiag.isNullOrBlank()) {
                            Text(
                                text = parseDiag,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(
                                        android.content.Context.CLIPBOARD_SERVICE,
                                    ) as android.content.ClipboardManager
                                    cm.setPrimaryClip(
                                        android.content.ClipData.newPlainText(
                                            "Moline",
                                            (currentName ?: "") + "\n" + parseDiag,
                                        ),
                                    )
                                    Toast.makeText(context, R.string.diag_copied, Toast.LENGTH_SHORT).show()
                                },
                            ) { Text(stringResource(R.string.diag_copy)) }
                        }
                        Button(
                            onClick = onRetry,
                            shape = LeafRadius.Control,
                            modifier = Modifier.padding(top = 10.dp),
                        ) { Text(stringResource(R.string.action_retry)) }
                    }
                }
            }

            if (model != null) {
                // 顶部工具条：缩放胶囊独占一行，布局页签在下一行独立排布，
                // 避免同一行内页签与胶囊互相挤压（页签多时被压缩、胶囊被挤出屏幕）。
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 54.dp, end = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Surface(
                            shape = LeafRadius.Capsule,
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 4.dp,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                surfaceView.fitToView()
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.zoom_percent, zoomPercent),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    if (layoutNames.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            val tabs = listOf(stringResource(R.string.space_model)) + layoutNames
                            tabs.forEachIndexed { i, name ->
                                val selected = layoutIndex == i
                                Surface(
                                    shape = LeafRadius.Capsule,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    shadowElevation = 4.dp,
                                    modifier = Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { layoutIndex = i },
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                // 快速模式提示胶囊（左下）：大图纸自动降载，明确告知而非卡死
                if (fastMode) {
                    Surface(
                        shape = LeafRadius.Capsule,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = 88.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.fast_mode),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                // 图纸对比指示胶囊（顶部居中）：显示对比图名称，可关闭
                if (compareModel != null && compareEnabled) {
                    Surface(
                        shape = LeafRadius.Capsule,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            // 让开缩放行与页签行，避免胶囊叠在页签上
                            .padding(top = if (layoutNames.isEmpty()) 104.dp else 152.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.compare_indicator, compareName ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(onClick = onCompareClear) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.compare_clear),
                                )
                            }
                        }
                    }
                }
                // 底部工具栏：常规 / 测量中 / 批注中 三态
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp),
                ) {
                    when {
                        measureMode != MeasureOverlay.Mode.NONE -> MeasureActionBar(
                            mode = measureMode,
                            onUndo = ::undoPoint,
                            onClear = ::clearMeasure,
                            onDone = ::stopMeasure,
                        )
                        annotateActive -> Row(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            ToolItem(Icons.Rounded.RadioButtonUnchecked, R.string.annotate_circle, Modifier.weight(1f)) {
                                annotateTool = AnnotateTool.CIRCLE
                            }
                            ToolItem(Icons.AutoMirrored.Rounded.TrendingFlat, R.string.annotate_arrow, Modifier.weight(1f)) {
                                annotateTool = AnnotateTool.ARROW
                            }
                            ToolItem(Icons.Rounded.TextFields, R.string.annotate_text, Modifier.weight(1f)) {
                                annotateTool = AnnotateTool.TEXT
                            }
                            ToolItem(Icons.AutoMirrored.Rounded.Undo, R.string.measure_undo, Modifier.weight(1f)) {
                                undoAnnotation()
                            }
                            ToolItem(Icons.Rounded.DeleteOutline, R.string.measure_clear, Modifier.weight(1f)) {
                                if (annotationLayer.items.isNotEmpty()) showAnnotateClear = true
                            }
                            ToolItem(Icons.Rounded.Close, R.string.measure_done, Modifier.weight(1f)) {
                                annotateActive = false
                                annotateTool = AnnotateTool.NONE
                                clearAnnotatePreview()
                            }
                        }
                        else -> Row(modifier = Modifier.fillMaxWidth()) {
                            ToolItem(Icons.Rounded.Fullscreen, R.string.fit_screen, Modifier.weight(1f)) {
                                surfaceView.fitToView()
                            }
                            ToolItem(Icons.Rounded.Layers, R.string.layer, Modifier.weight(1f)) {
                                showLayers = !showLayers
                            }
                            ToolItem(Icons.Rounded.Straighten, R.string.measure_entry, Modifier.weight(1f)) {
                                showMeasureTools = true
                            }
                            ToolItem(Icons.Rounded.TouchApp, R.string.measure_inspect, Modifier.weight(1f)) {
                                startMeasure(MeasureOverlay.Mode.INSPECT)
                            }
                            ToolItem(Icons.Rounded.Edit, R.string.annotate, Modifier.weight(1f)) {
                                annotateActive = true
                                annotateTool = AnnotateTool.NONE
                            }
                        }
                    }
                }
            }

            // 文字搜索浮层：顶部搜索框 + 结果列表，点击结果定位高亮
            if (showSearch && model != null) {
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_text_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            TextButton(onClick = {
                                showSearch = false
                                searchQuery = ""
                                surfaceView.setSearchHighlight(null)
                            }) { Text(stringResource(R.string.close)) }
                        }
                        if (searchQuery.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.search_result_count, searchResults.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .padding(top = 4.dp),
                            ) {
                                items(searchResults) { t ->
                                    Text(
                                        text = t.content.replace('\n', ' '),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                locateText(t)
                                            }
                                            .padding(vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            pick?.let { p ->
                ModalBottomSheet(
                    onDismissRequest = {
                        pick = null
                        overlay.selection = -1
                        surfaceView.setMeasureOverlay(overlay)
                    },
                    shape = LeafRadius.Sheet,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    InspectPanel(
                        result = p,
                        layerName = activeModel?.layers?.getOrNull(p.layerIndex)?.name.orEmpty(),
                        colorIndex = activeModel?.geometry?.colorIndices?.getOrNull(p.entityIndex) ?: 0,
                        lineWidth = activeModel?.geometry?.lineWidths?.getOrNull(p.entityIndex) ?: 0f,
                        diameter = MeasureMath.diameter(activeModel?.geometry, p.entityIndex),
                        measureUnit = measureUnit,
                        measureDecimals = measureDecimals,
                        onClose = {
                            pick = null
                            overlay.selection = -1
                            surfaceView.setMeasureOverlay(overlay)
                        },
                    )
                }
            }

            if (showLayers && model != null) {
                ModalBottomSheet(
                    onDismissRequest = { showLayers = false },
                    shape = LeafRadius.Sheet,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    LayerPanel(
                        layers = model.layers,
                        hiddenLayers = hiddenLayers,
                        entityCounts = layerCounts,
                        onToggle = { id, visible ->
                            hiddenLayers = if (visible) hiddenLayers - id else hiddenLayers + id
                        },
                        onClose = { showLayers = false },
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            }

            // 测量工具选择浮层
            if (showMeasureTools && model != null) {
                ModalBottomSheet(
                    onDismissRequest = { showMeasureTools = false },
                    shape = LeafRadius.Sheet,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    MeasureToolSheet(
                        snapEnabled = snapEnabled,
                        onToggleSnap = { onSnapEnabledChange(it) },
                        onSelect = { mode ->
                            showMeasureTools = false
                            startMeasure(mode)
                        },
                    )
                }
            }

            // 块属性 BOM（属性明细表）浮层
            if (showBom && model != null) {
                ModalBottomSheet(
                    onDismissRequest = { showBom = false },
                    shape = LeafRadius.Sheet,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    BomPanel(
                        groups = remember(model) { BomExtractor.extract(model) },
                        onExportCsv = {
                            showBom = false
                            exportBomCsv()
                        },
                        onClose = { showBom = false },
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            }

            // 测量报告浮层：本次会话已完成的测量清单
            if (showReport) {
                ModalBottomSheet(
                    onDismissRequest = { showReport = false },
                    shape = LeafRadius.Sheet,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    MeasureReportPanel(
                        records = measureLog.toList(),
                        title = reportTitle,
                        onExport = {
                            showReport = false
                            exportReport()
                        },
                        onClear = { measureLog.clear() },
                        onClose = { showReport = false },
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            }

            if (showInfo && model != null) {
                InfoDialog(
                    model = model,
                    name = currentName ?: "",
                    measureUnit = measureUnit,
                    measureDecimals = measureDecimals,
                    onDismiss = { showInfo = false },
                )
            }

            // 纸张出图：选纸张 / 比例 / 方向，导出 PNG 或 PDF
            if (showPlot && model != null) {
                PlotDialog(
                    paper = plotPaper,
                    scale = plotScale,
                    landscape = plotLandscape,
                    onPaperChange = { plotPaper = it },
                    onScaleChange = { plotScale = it },
                    onLandscapeChange = { plotLandscape = it },
                    onExportPng = {
                        showPlot = false
                        exportPlotPng()
                    },
                    onExportPdf = {
                        showPlot = false
                        exportPlotPdf()
                    },
                    onDismiss = { showPlot = false },
                )
            }

            if (showExport) {
                AlertDialog(
                    onDismissRequest = { showExport = false },
                    shape = LeafRadius.Dialog,
                    tonalElevation = 0.dp,
                    title = { Text(stringResource(R.string.action_export_png)) },
                    text = {
                        Text(stringResource(R.string.export_factor_hint))
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (factor in 1..3) {
                                val active = factor == exportFactor
                                TextButton(
                                    onClick = {
                                        showExport = false
                                        onExportFactorChange(factor)
                                        exportAt(factor)
                                    },
                                ) {
                                    Text(
                                        text = factor.toString() + "x",
                                        color = if (active) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showExport = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            // 批注文字输入
            if (pendingTextPos != null) {
                AlertDialog(
                    onDismissRequest = { pendingTextPos = null },
                    shape = LeafRadius.Dialog,
                    tonalElevation = 0.dp,
                    title = { Text(stringResource(R.string.annotate_text)) },
                    text = {
                        OutlinedTextField(
                            value = annotateTextInput,
                            onValueChange = { annotateTextInput = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { commitTextAnnotation() }) {
                            Text(stringResource(R.string.measure_done))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingTextPos = null }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            // 清除全部批注确认
            if (showAnnotateClear) {
                AlertDialog(
                    onDismissRequest = { showAnnotateClear = false },
                    shape = LeafRadius.Dialog,
                    tonalElevation = 0.dp,
                    title = { Text(stringResource(R.string.annotate_clear_confirm)) },
                    confirmButton = {
                        TextButton(onClick = {
                            showAnnotateClear = false
                            clearAllAnnotations()
                        }) { Text(stringResource(R.string.measure_clear)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAnnotateClear = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }
        }
    }
}

/** 测量进行中的操作条：提示文字 + 撤销 / 清除 / 完成。 */
@Composable
private fun MeasureActionBar(
    mode: MeasureOverlay.Mode,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when (mode) {
                MeasureOverlay.Mode.LENGTH -> stringResource(R.string.measure_hint_length)
                MeasureOverlay.Mode.POLYLINE -> stringResource(R.string.measure_hint_polyline)
                MeasureOverlay.Mode.AREA -> stringResource(R.string.measure_hint_area)
                MeasureOverlay.Mode.DISTANCE -> stringResource(R.string.measure_hint_distance)
                MeasureOverlay.Mode.DIAMETER -> stringResource(R.string.measure_hint_diameter)
                MeasureOverlay.Mode.INSPECT -> stringResource(R.string.attr_hint)
                else -> ""
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        // 撤销对逐点类测量（两点/连续/面积/点到线）有意义；直径/属性为单点拾取
        if (mode == MeasureOverlay.Mode.LENGTH || mode == MeasureOverlay.Mode.POLYLINE ||
            mode == MeasureOverlay.Mode.AREA || mode == MeasureOverlay.Mode.DISTANCE
        ) {
            TextButton(onClick = onUndo) {
                Text(stringResource(R.string.measure_undo))
            }
        }
        TextButton(onClick = onClear) {
            Text(stringResource(R.string.measure_clear))
        }
        TextButton(onClick = onDone) {
            Text(
                text = stringResource(R.string.measure_done),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** 纸张出图对话框：纸张 / 比例 / 方向 + PNG / PDF 导出。 */
@Composable
private fun PlotDialog(
    paper: PaperExporter.PaperSize,
    scale: Int,
    landscape: Boolean,
    onPaperChange: (PaperExporter.PaperSize) -> Unit,
    onScaleChange: (Int) -> Unit,
    onLandscapeChange: (Boolean) -> Unit,
    onExportPng: () -> Unit,
    onExportPdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scales = listOf(1, 50, 100, 200, 500, 1000)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = LeafRadius.Dialog,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.plot_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.plot_paper),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaperExporter.PaperSize.entries.forEach { p ->
                        PlotChip(
                            label = p.name,
                            selected = p == paper,
                            onClick = { onPaperChange(p) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.plot_scale),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    scales.forEach { s ->
                        PlotChip(
                            label = "1:$s",
                            selected = s == scale,
                            onClick = { onScaleChange(s) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.plot_orientation),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlotChip(
                        label = stringResource(R.string.plot_portrait),
                        selected = !landscape,
                        onClick = { onLandscapeChange(false) },
                        modifier = Modifier.weight(1f),
                    )
                    PlotChip(
                        label = stringResource(R.string.plot_landscape),
                        selected = landscape,
                        onClick = { onLandscapeChange(true) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.plot_center_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onExportPng) { Text(stringResource(R.string.plot_export_png)) }
                TextButton(onClick = onExportPdf) { Text(stringResource(R.string.plot_export_pdf)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 出图选项小块：选中品牌蓝底白字，未选中浅灰。 */
@Composable
private fun PlotChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = LeafRadius.Control,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        onClick = onClick,
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 2.dp),
        )
    }
}

/** 测量工具选择浮层：五种测量工具 + 对象捕捉开关。 */
@Composable
private fun MeasureToolSheet(
    snapEnabled: Boolean,
    onToggleSnap: (Boolean) -> Unit,
    onSelect: (MeasureOverlay.Mode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.measure_tool_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        ToolRow(
            icon = Icons.Rounded.Straighten,
            titleRes = R.string.measure_tool_length,
            hintRes = R.string.measure_tool_length_hint,
        ) { onSelect(MeasureOverlay.Mode.LENGTH) }
        ToolRow(
            icon = Icons.Rounded.Timeline,
            titleRes = R.string.measure_tool_polyline,
            hintRes = R.string.measure_tool_polyline_hint,
        ) { onSelect(MeasureOverlay.Mode.POLYLINE) }
        ToolRow(
            icon = Icons.Rounded.SquareFoot,
            titleRes = R.string.measure_tool_area,
            hintRes = R.string.measure_tool_area_hint,
        ) { onSelect(MeasureOverlay.Mode.AREA) }
        ToolRow(
            icon = Icons.Rounded.Height,
            titleRes = R.string.measure_tool_distance,
            hintRes = R.string.measure_tool_distance_hint,
        ) { onSelect(MeasureOverlay.Mode.DISTANCE) }
        ToolRow(
            icon = Icons.Rounded.Architecture,
            titleRes = R.string.measure_tool_diameter,
            hintRes = R.string.measure_tool_diameter_hint,
        ) { onSelect(MeasureOverlay.Mode.DIAMETER) }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.measure_snap),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.measure_snap_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = snapEnabled,
                onCheckedChange = onToggleSnap,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** 测量工具行：图标 + 标题 + 说明，整行可点。 */
@Composable
private fun ToolRow(
    icon: ImageVector,
    @StringRes titleRes: Int,
    @StringRes hintRes: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(hintRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 工具栏单项：图标 + 小字标签，整格可点（关闭默认 ripple，按项目规范不加水波纹）。 */
@Composable
private fun ToolItem(
    icon: ImageVector,
    @StringRes labelRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun InfoDialog(
    model: DrawingModel,
    name: String,
    measureUnit: MeasureUnit,
    measureDecimals: Int,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = LeafRadius.Dialog,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.file_info)) },
        text = {
            Column {
                InfoRow(stringResource(R.string.info_name), name)
                InfoRow(stringResource(R.string.info_format), model.stats.format)
                InfoRow(stringResource(R.string.info_entities), model.entityCount.toString())
                InfoRow(stringResource(R.string.info_texts), model.textCount.toString())
                InfoRow(stringResource(R.string.info_layers), model.layers.size.toString())
                InfoRow(stringResource(R.string.info_skipped), model.skippedCount.toString())
                InfoRow(stringResource(R.string.info_parse_time), model.stats.durationMs.toString() + " ms")
                InfoRow(
                    stringResource(R.string.info_bounds),
                    MeasureMath.formatUnit(model.bounds.width, measureUnit, decimals = measureDecimals) + " × " +
                        MeasureMath.formatUnit(model.bounds.height, measureUnit, decimals = measureDecimals),
                )
                if (model.layouts.isNotEmpty()) {
                    InfoRow(stringResource(R.string.info_layouts), model.layouts.size.toString())
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 属性面板内容：只读展示选中实体属性（ADR-013），由 Material3 底部弹层承载。 */
@Composable
private fun InspectPanel(
    result: HitTester.PickResult,
    layerName: String,
    colorIndex: Int,
    lineWidth: Float,
    /** 圆形对象直径（圆/椭圆长轴）；非圆形为 0，不展示该行。 */
    diameter: Float,
    measureUnit: MeasureUnit,
    measureDecimals: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.attr_title),
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        InfoRow(stringResource(R.string.attr_type), typeLabel(result.type))
        InfoRow(stringResource(R.string.attr_layer), layerName)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.attr_color),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "ACI " + colorIndex,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        InfoRow(
            stringResource(R.string.attr_line_width),
            if (lineWidth > 0f) {
                MeasureMath.format(lineWidth) + " (1/100 mm)"
            } else {
                stringResource(R.string.attr_line_width_default)
            },
        )
        InfoRow(stringResource(R.string.attr_vertices), result.vertexCount.toString())
        if (diameter > 0f) {
            InfoRow(
                stringResource(R.string.attr_diameter),
                MeasureMath.formatUnit(diameter, measureUnit, decimals = measureDecimals),
            )
        }
        if (result.length > 0f) {
            InfoRow(
                stringResource(R.string.attr_length),
                MeasureMath.formatUnit(result.length, measureUnit, decimals = measureDecimals),
            )
        }
    }
}

/** 测量报告浮层：会话内已完成测量清单，可导出 PDF 或清空。 */
@Composable
private fun MeasureReportPanel(
    records: List<MeasureRecord>,
    title: String,
    onExport: () -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onExport, enabled = records.isNotEmpty()) {
                Text(stringResource(R.string.report_export))
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                )
            }
        }
        if (records.isEmpty()) {
            Text(
                text = stringResource(R.string.report_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .padding(top = 8.dp),
            ) {
                items(records.size) { i ->
                    val r = records[i]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${i + 1}. ${r.typeLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = r.valueText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            TextButton(onClick = onClear, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.report_clear))
            }
        }
    }
}

/** 块属性 BOM 浮层：按块名分组展示属性明细，可导出 CSV。 */
@Composable
private fun BomPanel(
    groups: List<BomExtractor.Group>,
    onExportCsv: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.bom_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onExportCsv, enabled = groups.isNotEmpty()) {
                Text(stringResource(R.string.bom_export_csv))
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.close),
                )
            }
        }
        if (groups.isEmpty()) {
            Text(
                text = stringResource(R.string.bom_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(top = 8.dp),
            ) {
                for (g in groups) {
                    item(key = "head_${g.blockName}") { BomGroupHeader(g) }
                    item(key = "table_${g.blockName}") { BomGroupTable(g) }
                    item(key = "gap_${g.blockName}") { Spacer(Modifier.height(14.dp)) }
                }
            }
        }
    }
}

@Composable
private fun BomGroupHeader(group: BomExtractor.Group) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.blockName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.bom_count) + " " + group.count,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 单块属性表：首行标签，其后每行一个块引用实例；列数多时可横向滚动。 */
@Composable
private fun BomGroupTable(group: BomExtractor.Group) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 6.dp),
    ) {
        Row {
            for ((tag, _) in group.tags) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier
                        .widthIn(min = 76.dp)
                        .padding(end = 12.dp),
                )
            }
        }
        for (row in group.rows) {
            val values = row.attribs.toMap()
            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                for ((tag, _) in group.tags) {
                    Text(
                        text = values[tag].orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        modifier = Modifier
                            .widthIn(min = 76.dp)
                            .padding(end = 12.dp),
                    )
                }
            }
        }
    }
}

/** 实体类型显示名：全部走字符串资源（ADR-024 清理硬编码文案债）。 */
@Composable
private fun typeLabel(type: EntityType): String = when (type) {
    EntityType.LINE -> stringResource(R.string.entity_line)
    EntityType.LWPOLYLINE, EntityType.POLYLINE -> stringResource(R.string.entity_polyline)
    EntityType.CIRCLE -> stringResource(R.string.entity_circle)
    EntityType.ARC -> stringResource(R.string.entity_arc)
    EntityType.TEXT -> stringResource(R.string.entity_text)
    EntityType.MTEXT -> stringResource(R.string.entity_mtext)
    EntityType.INSERT -> stringResource(R.string.entity_insert)
    EntityType.ELLIPSE -> stringResource(R.string.entity_ellipse)
    EntityType.SPLINE -> stringResource(R.string.entity_spline)
    EntityType.SOLID -> stringResource(R.string.entity_solid)
    EntityType.HATCH -> stringResource(R.string.entity_hatch)
    EntityType.POINT -> stringResource(R.string.entity_point)
    EntityType.UNKNOWN -> stringResource(R.string.entity_unknown)
}

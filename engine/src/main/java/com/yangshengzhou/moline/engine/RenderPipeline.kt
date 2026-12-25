package com.yangshengzhou.moline.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.Typeface
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.HatchLoops
import com.yangshengzhou.moline.core.HatchPattern
import com.yangshengzhou.moline.core.HitTester
import com.yangshengzhou.moline.core.isTrueColor
import com.yangshengzhou.moline.core.trueColorRgb
import com.yangshengzhou.moline.core.RTree
import com.yangshengzhou.moline.core.ShxFonts
import com.yangshengzhou.moline.core.TextEntity
import com.yangshengzhou.moline.core.TextRun

/**
 * 渲染管线：视口裁剪（R-tree）→ LOD → Canvas 绘制。
 * 同时承载测量覆盖层与属性选中高亮（ADR-012 / ADR-013）。
 * 离屏导出复用本管线（ADR-014）。
 *
 * 坐标约定：几何与覆盖层在「世界坐标」绘制（画布已 concat 视图矩阵）；
 * 文字与测量数值标签在「屏幕坐标」绘制，避免 Y 翻转导致文字镜像。
 *
 * 线宽注意：画布已 concat 视图矩阵，世界线宽会被 scale 再缩放。
 * 因此所有线宽统一按「屏幕像素 / scale」换算回世界单位，保证缩放时线宽稳定可见。
 */
class RenderPipeline(private val viewMatrix: ViewMatrix) {

    @Volatile private var hiddenLayers: Set<Int> = emptySet()

    /**
     * 渲染快照：几何模型 + R-tree + 线型资源作为一个整体原子发布。
     * UI 线程的 pick/snap 与渲染线程的 draw 都读取同一快照引用，
     * 避免 setModel 重建 R-tree 期间出现「新几何 + 旧树」下标越界。
     */
    private class Snapshot(
        val model: DrawingModel,
        val rtree: RTree,
        val ltEffects: Array<PathEffect?>,
        val ltPeriods: FloatArray,
        /** HATCH 实体号 → 填充环表项（外环 + 孔洞 + 图案），渲染按 EVEN_ODD 填充。 */
        val hatchByEntity: Map<Int, HatchLoops>,
    )

    @Volatile private var snapshot: Snapshot? = null

    /** 覆盖层：测量取点 + 属性选中；由渲染线程读取（volatile 快照）。 */
    @Volatile
    var overlay: MeasureOverlay? = null

    /** 批注层：审图红圈 / 箭头 / 文字 / 画笔；渲染线程只读。 */
    @Volatile
    var annotations: AnnotationLayer? = null

    /**
     * 字体替换解析器：入参为 STYLE 原始字体文件名（可能为空），
     * 返回目标 [Typeface]；返回 null 时回退到 [fallbackTypeface]。
     * 由上层（设置）下发，渲染线程读取，解析结果内部缓存。
     */
    @Volatile
    var fontResolver: ((String) -> Typeface?)? = null
        set(value) {
            field = value
            // 解析器变更后旧映射全部失效，否则设置里改字体仍显示旧结果
            synchronized(fontCache) { fontCache.clear() }
        }

    /** 无字体命中时的兜底字体（由应用下发打包字体，不使用系统字族）。 */
    @Volatile
    var fallbackTypeface: Typeface? = null

    /** 已解析字体缓存（源字体名 → Typeface 或 null），避免逐帧重复 create。 */
    private val fontCache = HashMap<String, Typeface?>()

    /** 空字体名的缓存键，与真实 SHX 名区分。 */
    private val EMPTY_FONT_KEY = "\u0000"

    /** 文字搜索高亮框（世界坐标 minX,minY,maxX,maxY）；null = 无高亮。 */
    @Volatile
    var searchHighlight: FloatArray? = null

    /** 图纸对比：第二张图纸以固定强调色叠加显示（坐标系按包围盒中心对齐）。 */
    @Volatile
    var compareModel: DrawingModel? = null

    /** 对比层可见开关。 */
    @Volatile
    var compareVisible: Boolean = false

    /** 对比层世界坐标偏移（主图中心 − 对比图中心）。 */
    @Volatile
    var compareOffsetX: Float = 0f
    @Volatile
    var compareOffsetY: Float = 0f

    /** 对比层 R-tree 缓存（构建耗时，仅渲染线程重建）。 */
    private var compareRtree: RTree? = null
    private var compareBuiltFor: DrawingModel? = null

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.MITER
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val entityPath = Path()
    private val hatchPath = Path()
    private val annotationPath = Path()
    private val shxPath = Path()
    private val scratch = FloatArray(2)
    private val scratch2 = FloatArray(2)
    private val compareVisibleScratch = ArrayList<Int>(128)

    // 可见实体列表逐帧复用（手势缩放/平移时每帧调用，避免重复分配）
    private val visibleScratch = ArrayList<Int>(256)

    // 覆盖层画笔常驻复用，避免每帧分配（测量/属性模式高频重绘）；颜色在 draw() 帧级按底色设置
    private val overlayLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val overlayPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val overlayFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val overlayPath = Path()
    private val overlayLabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1F2329.toInt()
        textSize = 13f
    }
    private val overlayLabelBgPaint = Paint().apply { color = 0xCCFFFFFF.toInt() }
    private val selectionStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val selectionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val annotationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val annotationTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 5f), 0f)
    }

    /** 富文本按行拆分结果缓存：模型只读，拆分结果可复用，避免每帧重建对象。 */
    private val richLineCache = HashMap<TextEntity, List<List<TextRun>>>()

    fun setModel(model: DrawingModel): RenderPipeline {
        val rtree = RTree.build({ i -> model.geometry.boundsOf(i) }, model.entityCount)
        val effects = arrayOfNulls<PathEffect?>(model.linetypes.size)
        val periods = FloatArray(model.linetypes.size)
        buildLinetypeEffects(model, effects, periods)
        val hatchByEntity = HashMap<Int, HatchLoops>()
        for (h in model.geometry.hatchLoops) hatchByEntity[h.entityIndex] = h
        richLineCache.clear()
        // 先构建完所有派生资源，最后一次赋值发布；读取方只会看到完整快照。
        snapshot = Snapshot(model, rtree, effects, periods, hatchByEntity)
        return this
    }

    /**
     * 预构建线型 PathEffect（世界单位段长，缩放无关，可整表缓存）。
     * LTYPE 49 段序列按奇偶映射为 DashPathEffect 的 on/off 交替区间，
     * 0 长度点段以 0.01 世界单位近似（点画线视觉等效）。
     */
    private fun buildLinetypeEffects(
        model: DrawingModel,
        effects: Array<PathEffect?>,
        periods: FloatArray,
    ) {
        val patterns = model.linetypes
        for (id in 1 until patterns.size) {
            val items = patterns[id]
            if (items.size < 2) continue
            val n = items.size + (items.size and 1) // 奇数段补一个 gap 保证 on/off 成对
            val intervals = FloatArray(n)
            var period = 0f
            for (i in 0 until n) {
                val v = kotlin.math.abs(if (i < items.size) items[i] else 0.01f)
                // 非有限值（NaN/Infinity）无法参与 DashPathEffect，退化为点段
                val seg = if (v.isFinite() && v > 0.01f) v else 0.01f
                intervals[i] = seg
                period += seg
            }
            if (period <= 0f) continue
            periods[id] = period
            effects[id] = DashPathEffect(intervals, 0f)
        }
    }

    fun setLayerFilter(hidden: Set<Int>): RenderPipeline {
        hiddenLayers = hidden
        return this
    }

    /**
     * 画布底色模式（ADR-048）：查看固定为专业深色 RGB(32,40,48) + 自适应网格（浩辰 CAD 风格），
     * 仅 PDF 导出切白底；由 UI 线程写入，渲染线程每帧读取。
     */
    @Volatile var canvasMode: Int = CANVAS_SLATE

    /** 深色画布网格显示开关（设置项，UI 线程写入）。 */
    @Volatile var gridVisible: Boolean = true

    /** 线宽渲染开关：false 时全部实体按统一细线绘制。 */
    @Volatile var lineWidthsEnabled: Boolean = true

    /** 文字显示倍率：设置档位映射的缩放系数（1x/1.4x/1.8x）。 */
    @Volatile var textScaleFactor: Float = 1f

    /**
     * 快速模式：大图纸 / 内存吃紧时由上层开启，牺牲细节换流畅——
     * 统一细线、禁用虚线、跳过屏幕上过小的实体与文字。
     */
    @Volatile var fastMode: Boolean = false

    /**
     * 导出模式（PDF / PNG）：关闭 LOD 抽稀与文字过滤，保证打印成品完整。
     * 屏幕查看仍按缩放分级，离线出图不能只剩粗线框。
     */
    @Volatile var exportMode: Boolean = false

    /**
     * LOD 层级：0 全细节 / 1 平衡 / 2 极速，按缩放自动分级（含滞后可防抖），
     * [fastMode] 时强制 2。仅渲染线程 draw() 读写。
     */
    private var lodLevel = 0

    /** 当前帧墨线颜色：draw() 开头按 canvasMode 决定，渲染线程内使用。 */
    @Volatile private var currentInk: Int = INK

    /** 主绘制入口。canvas 尺寸应等于 viewMatrix 的 viewWidth/viewHeight。 */
    fun draw(canvas: Canvas) {
        val bg = if (canvasMode == CANVAS_WHITE) Color.WHITE else BG_SLATE
        canvas.drawColor(bg)
        // 深色画布下 ACI 7 反相为白，保证线条可读；白底画布用近黑墨线
        currentInk = if (canvasMode == CANVAS_WHITE) INK else Color.WHITE
        // 品牌叠层色随底色自适应（ADR-032）：白底深墨青 / 深色底浅墨青
        val brandInk = if (canvasMode == CANVAS_WHITE) BRAND_INK_DEEP else BRAND_INK_LIGHT
        overlayLinePaint.color = brandInk
        overlayPointPaint.color = brandInk
        // 面积圈定半透明填充：品牌色的 18% 透明度
        overlayFillPaint.color = (brandInk and 0x00FFFFFF) or 0x2E000000
        selectionStrokePaint.color = brandInk
        selectionFillPaint.color = 0x33000000 or (brandInk and 0xFFFFFF)
        val snap = snapshot ?: return
        val m = snap.model
        val vm = viewMatrix
        val g = m.geometry
        if (g.entityCount == 0) return

        val scale = vm.scale
        if (!scale.isFinite() || scale <= 0f) return
        lodLevel = if (exportMode) 0 else resolveLod(scale)
        val rect = vm.visibleWorldRect()
        val viewBox = BoundingBox(rect[0], rect[1], rect[2], rect[3])

        val rt = snap.rtree
        val visible = visibleScratch
        visible.clear()
        // R-tree 叶子已按实体包围盒精判相交，无需再逐实体复查
        rt.queryVisible(viewBox, visible)

        canvas.save()
        vm.applyTo(canvas)
        drawGrid(canvas, vm, rect)
        for (entityIndex in visible) {
            val layerIndex = g.layerOf(entityIndex)
            if (hiddenLayers.contains(layerIndex)) continue
            val type = g.typeOf(entityIndex)
            if (!isBaseEntity(type)) continue
            val layer = m.layers.getOrNull(layerIndex)
            if (layer != null && layer.isFrozen) continue
            // 仅在显式快速模式（超大图纸/内存吃紧）下抽稀过小实体；
            // 常规查看不再因缩放丢弃任何实体，保证细节完整。
            if (fastMode) {
                val b = g.boundsOf(entityIndex)
                if (maxOf(b.width, b.height) * scale < FAST_MIN_SCREEN_SIZE * 2f) continue
            }
            drawEntity(canvas, m, entityIndex, scale)
        }
        drawOverlayWorld(canvas, scale)
        drawCompareWorld(canvas, scale)
        drawAnnotationsWorld(canvas, scale)
        canvas.restore()

        drawTexts(canvas, m, scale)
        drawAnnotationsText(canvas, scale)
        drawSearchHighlight(canvas, scale)
        drawOverlayLabel(canvas, vm.viewWidth.toInt())
    }

    /**
     * 按缩放自动分级并施加滞后：升级（更粗糙）立即生效保证流畅，
     * 降级（更精细）需越过阈值，避免缩放时细节反复抖动。
     */
    private fun resolveLod(scale: Float): Int {
        if (fastMode) return 2
        val target = when {
            scale < 0.03f -> 2
            scale < 0.15f -> 1
            else -> 0
        }
        if (target == lodLevel) return lodLevel
        if (target > lodLevel) return target
        val threshold = when (lodLevel) {
            2 -> 0.045f
            1 -> 0.22f
            else -> 0f
        }
        return if (scale > threshold) target else lodLevel
    }

    private fun isBaseEntity(type: EntityType): Boolean = when (type) {
        EntityType.LINE, EntityType.LWPOLYLINE, EntityType.POLYLINE,
        EntityType.CIRCLE, EntityType.ARC, EntityType.ELLIPSE, EntityType.SOLID,
        EntityType.SPLINE, EntityType.HATCH,
        -> true
        else -> false
    }

    /**
     * 世界坐标网格（ADR-048，浩辰 CAD 风格）：仅在深色画布绘制。
     * 步长按 1-2-5 序列自适应缩放，使屏幕上网格间距保持在 24~120px；
     * 每 10 格绘一条加亮主网格线。白底模式不画网格（贴近打印习惯）。
     */
    private fun drawGrid(canvas: Canvas, vm: ViewMatrix, rect: FloatArray) {
        if (canvasMode == CANVAS_WHITE || !gridVisible) return
        val rawStep = GRID_TARGET_PX / vm.scale
        if (rawStep <= 0f || !rawStep.isFinite()) return
        val mag = 10.0.pow(floor(log10(rawStep.toDouble()))).toFloat()
        val norm = rawStep / mag
        var step = when {
            norm < 1.5f -> mag
            norm < 3.5f -> 2f * mag
            norm < 7.5f -> 5f * mag
            else -> 10f * mag
        }
        // 帧预算：单帧网格线数超上限时加倍步长抽稀，避免缩远时绘制量爆炸。
        val worldW = rect[2] - rect[0]
        val worldH = rect[3] - rect[1]
        // 极端缩小/损坏视图矩阵下 worldW 可能为 Infinity，直接跳过避免死循环
        if (!worldW.isFinite() || !worldH.isFinite()) return
        while ((worldW / step + worldH / step + 2f) > MAX_GRID_LINES) {
            step *= 2f
        }
        gridPaint.strokeWidth = 1f / vm.scale
        // 次网格
        gridPaint.color = GRID_MINOR
        var x = floor(rect[0] / step) * step
        while (x <= rect[2]) {
            canvas.drawLine(x, rect[1], x, rect[3], gridPaint)
            x += step
        }
        var y = floor(rect[1] / step) * step
        while (y <= rect[3]) {
            canvas.drawLine(rect[0], y, rect[2], y, gridPaint)
            y += step
        }
        // 主网格：每 10 格一条
        val major = step * 10f
        gridPaint.color = GRID_MAJOR
        var mx = floor(rect[0] / major) * major
        while (mx <= rect[2]) {
            canvas.drawLine(mx, rect[1], mx, rect[3], gridPaint)
            mx += major
        }
        var my = floor(rect[1] / major) * major
        while (my <= rect[3]) {
            canvas.drawLine(rect[0], my, rect[2], my, gridPaint)
            my += major
        }
    }

    /** 世界单位线宽：按屏幕像素换算，最小 1 屏幕像素（lineWidth 为 DXF 线宽，1/100 mm，0=默认）。 */
    private fun worldStrokeWidth(lineWidth: Float, scale: Float): Float {
        // 统一细线 / LOD 层级：固定 1 屏幕像素（换算回世界单位），否则缩远时线宽趋近 0 导致整图不可见
        if (!lineWidthsEnabled || lodLevel >= 1) return 1f / scale
        val px = if (lineWidth > 0f) lineWidth / 100f * scale else 1f
        return px.coerceAtLeast(1f) / scale
    }

    private fun drawEntity(canvas: Canvas, m: DrawingModel, entityIndex: Int, scale: Float) {
        val g = m.geometry
        val type = g.typeOf(entityIndex)
        if (type == EntityType.TEXT || type == EntityType.MTEXT) return
        if (type == EntityType.HATCH) {
            drawHatch(canvas, m, entityIndex, scale)
            return
        }

        // 按 ACI 索引色渲染（BYLAYER/BYBLOCK 已在解析与块展开阶段解析为实际索引）；
        // ACI 7（白）在白底画黑、黑底画白，与主流 CAD 显示规则一致
        val color = entityColor(m, entityIndex)
        linePaint.color = color
        fillPaint.color = color
        linePaint.strokeWidth = worldStrokeWidth(g.lineWidths[entityIndex], scale)
        // 线型：屏幕上虚线周期小于阈值时退化为实线（LOD，避免远视图碎点噪声）
        linePaint.pathEffect = dashEffectFor(m, g.linetypeOf(entityIndex), scale, type)

        entityPath.reset()
        val hasFill = buildEntityPath(entityPath, g, entityIndex)
        if (hasFill) {
            canvas.drawPath(entityPath, fillPaint)
        }
        canvas.drawPath(entityPath, linePaint)
        linePaint.pathEffect = null
    }

    /**
     * HATCH 填充：全部环按 EVEN_ODD 规则填充（外环减去孔洞，嵌套岛自动回填），
     * 再描全部边界。替代此前只填第 1 环、孔洞被实填的降级实现。
     */
    private fun drawHatch(canvas: Canvas, m: DrawingModel, entityIndex: Int, scale: Float) {
        val g = m.geometry
        val hatch = snapshot?.hatchByEntity?.get(entityIndex) ?: return
        val loops = hatch.loops
        if (loops.isEmpty()) return
        hatchPath.reset()
        hatchPath.fillType = Path.FillType.EVEN_ODD
        var hasLoop = false
        for (lp in loops) {
            if (lp.size < 6) continue
            hatchPath.moveTo(lp[0], lp[1])
            var i = 2
            while (i + 1 < lp.size) {
                hatchPath.lineTo(lp[i], lp[i + 1])
                i += 2
            }
            hatchPath.close()
            hasLoop = true
        }
        if (!hasLoop) return
        val color = entityColor(m, entityIndex)
        val pattern = hatch.pattern
        if (hatch.solidFill || pattern == null) {
            fillPaint.color = color
            canvas.drawPath(hatchPath, fillPaint)
        } else {
            drawHatchPattern(canvas, m, entityIndex, hatchPath, pattern, scale)
        }
        linePaint.color = color
        linePaint.strokeWidth = worldStrokeWidth(g.lineWidths[entityIndex], scale)
        linePaint.pathEffect = null
        canvas.drawPath(hatchPath, linePaint)
    }

    /** 图案填充：按图案线族生成平行线，裁剪到 HATCH 边界（含孔洞）。 */
    private fun drawHatchPattern(
        canvas: Canvas,
        m: DrawingModel,
        entityIndex: Int,
        clip: Path,
        pattern: HatchPattern,
        scale: Float,
    ) {
        val b = m.geometry.boundsOf(entityIndex)
        if (b.isEmpty) return
        val diag = sqrt(b.width * b.width + b.height * b.height) * 2f + 1f
        linePaint.color = entityColor(m, entityIndex)
        linePaint.strokeWidth = worldStrokeWidth(m.geometry.lineWidths[entityIndex], scale)
        val corners = floatArrayOf(b.minX, b.minY, b.maxX, b.minY, b.minX, b.maxY, b.maxX, b.maxY)
        canvas.save()
        canvas.clipPath(clip)
        var totalLines = 0
        for (pl in pattern.lines) {
            if (totalLines > 50000) break
            val spacing = sqrt(pl.offsetX * pl.offsetX + pl.offsetY * pl.offsetY)
            if (spacing < 1e-6f) continue
            val rad = Math.toRadians(pl.angle.toDouble())
            val dx = cos(rad).toFloat()
            val dy = sin(rad).toFloat()
            val ux = pl.offsetX / spacing
            val uy = pl.offsetY / spacing
            var kMin = Float.MAX_VALUE
            var kMax = -Float.MAX_VALUE
            var ci = 0
            while (ci < corners.size) {
                val proj = ((corners[ci] - pl.originX) * ux + (corners[ci + 1] - pl.originY) * uy) / spacing
                if (proj < kMin) kMin = proj
                if (proj > kMax) kMax = proj
                ci += 2
            }
            val k0 = floor(kMin).toInt() - 1
            val k1 = ceil(kMax).toInt() + 1
            if (k1 - k0 > 20000) continue
            linePaint.pathEffect = if (pl.dashes.isEmpty()) {
                null
            } else {
                val intervals = FloatArray(pl.dashes.size) { pl.dashes[it].coerceAtLeast(0.001f) }
                DashPathEffect(intervals, 0f)
            }
            for (k in k0..k1) {
                val cx = pl.originX + k * pl.offsetX
                val cy = pl.originY + k * pl.offsetY
                canvas.drawLine(cx - dx * diag, cy - dy * diag, cx + dx * diag, cy + dy * diag, linePaint)
            }
            totalLines += k1 - k0 + 1
        }
        canvas.restore()
        linePaint.pathEffect = null
    }

    /** 实体线型效果：SOLID 填充体不虚线；周期过小（<4px）画实线省绘制开销与视觉噪声。 */
    private fun dashEffectFor(m: DrawingModel, ltId: Int, scale: Float, type: EntityType): PathEffect? {
        if (lodLevel >= 1) return null
        if (ltId <= 0 || type == EntityType.SOLID) return null
        val snap = snapshot ?: return null
        if (ltId >= snap.ltEffects.size) return null
        if (snap.ltPeriods[ltId] * scale < MIN_DASH_PX) return null
        return snap.ltEffects[ltId]
    }

    /** 实体显示色：实体色缺省时取图层色，ACI 7/255（白）按画布底色反相为墨线色。 */
    private fun entityColor(m: DrawingModel, entityIndex: Int): Int {
        val g = m.geometry
        val layerAci = m.layers.getOrNull(g.layerOf(entityIndex))?.colorIndex ?: 7
        val c = g.colorIndices[entityIndex]
        if (isTrueColor(c)) return 0xFF000000.toInt() or trueColorRgb(c)
        return displayColor(if (c <= 0 || c == 256) layerAci else c)
    }

    /** 文字显示色：与几何实体同一套 ACI 规则。 */
    private fun textColor(m: DrawingModel, text: TextEntity): Int {
        val layerAci = m.layers.getOrNull(text.layerIndex)?.colorIndex ?: 7
        val c = text.colorIndex
        if (isTrueColor(c)) return 0xFF000000.toInt() or trueColorRgb(c)
        return displayColor(if (c <= 0 || c == 256) layerAci else c)
    }

    /** ACI → 画布 RGB：白色系随底色反相（白底显黑 / 黑底显白）；深色底用提亮调色板保证可读。 */
    private fun displayColor(aci: Int): Int {
        // 0（BYBLOCK）/7/255 在深色画布上不可见，统一按当前墨线色处理
        if (aci == 0 || aci == 7 || aci == 255) return currentInk
        val idx = aci.coerceIn(0, 255)
        return if (canvasMode == CANVAS_WHITE) ACI[idx] else ACI_DARK[idx]
    }

    /** 字体替换：按 STYLE 原始字体名查设置映射，命中即返回目标 Typeface（结果缓存）。 */
    private fun resolveTypeface(text: TextEntity): Typeface? {
        val resolver = fontResolver ?: return fallbackTypeface
        val file = text.fontFile.trim()
        val key = if (file.isEmpty()) EMPTY_FONT_KEY else file.uppercase()
        return synchronized(fontCache) {
            if (!fontCache.containsKey(key)) {
                fontCache[key] = runCatching { resolver(file) }.getOrNull()
            }
            fontCache[key]
        }
    }

    /** 文字在屏幕坐标绘制（绕过视图矩阵的 Y 翻转）；支持多行、垂直对齐、宽度因子与 FIT 拉伸。 */
    private fun drawTexts(canvas: Canvas, m: DrawingModel, scale: Float) {
        val g = m.geometry
        for (text in g.textEntities) {
            val layerIndex = text.layerIndex
            if (hiddenLayers.contains(layerIndex)) continue
            val layer = m.layers.getOrNull(layerIndex)
            if (layer != null && layer.isFrozen) continue
            // 文字不随缩放隐藏（对齐参照查看器）：屏上过小时按最小可读尺寸兜底，
            // 整图适配视图下标注仍然可见，放大后恢复真实字高
            val size = (text.height * scale * textScaleFactor).let {
                if (it.isFinite() && it > 0f) it.coerceAtLeast(MIN_TEXT_SCREEN_PX) else MIN_TEXT_SCREEN_PX
            }
            // 先做视口裁剪再拆分多行，屏外文字零成本（大图屏外文字通常占多数）
            viewMatrix.worldToScreen(text.insertX, text.insertY, scratch)
            val sx = scratch[0]
            val sy = scratch[1]
            if (sx < -200f || sx > viewMatrix.viewWidth + 200f) continue
            if (sy < -200f || sy > viewMatrix.viewHeight + 200f) continue
            val lines = text.content.split('\n')
            // 行距取 AutoCAD 默认单倍行距 ≈ 1.66 倍字高
            val lineHeight = size * 1.66f
            val widthFactor = if (text.widthFactor > 0f) text.widthFactor else 1f
            val rotDeg = if (text.rotation.isFinite()) -Math.toDegrees(text.rotation.toDouble()).toFloat() else 0f

            // 垂直对齐偏移（随文字旋转的本地坐标）：基线/底=0，中=块中心对锚点，顶=锚点在块顶
            val dy = when (text.verticalAlign) {
                2 -> (size - (lines.size - 1) * lineHeight) / 2f
                3 -> size
                1 -> -(lines.size - 1) * lineHeight
                else -> 0f
            }

            // 已导入 SHX：用形文件笔画本体绘制（与 AutoCAD 单线字一致），未导入走 TrueType 替换
            if (drawShxText(canvas, m, text, sx, sy, size, dy, lineHeight, scale, widthFactor, rotDeg)) continue

            // MTEXT 富文本：存在粗体/斜体/颜色/字高差异时按片段逐段绘制
            if (text.runs.any { it.bold || it.italic || it.colorIndex != 0 || it.heightScale != 1f }) {
                drawRichText(canvas, m, text, sx, sy, size, dy, lineHeight, rotDeg)
                continue
            }

            textPaint.color = textColor(m, text)
            textPaint.textSize = size
            // 字体替换优先（用户设置）；未命中回退到打包兜底字体
            textPaint.typeface = resolveTypeface(text) ?: fallbackTypeface
            textPaint.textSkewX = if (text.obliqueSkew.isFinite()) text.obliqueSkew else 0f
            textPaint.textAlign = when (text.align) {
                1 -> Paint.Align.CENTER
                2 -> Paint.Align.RIGHT
                else -> Paint.Align.LEFT
            }
            // FIT/ALIGNED 拉伸：按两点距与实际字宽之比水平缩放；普通文字用字宽因子
            // （先复位缩放再测量，避免上一实体残留的 textScaleX 影响测宽）
            textPaint.textScaleX = 1f
            val stretch: Float = if (text.fitWidth > 0f) {
                val measured = textPaint.measureText(lines.firstOrNull() ?: "")
                if (measured > 0f) (text.fitWidth * scale / measured).coerceIn(0.25f, 4f) else 1f
            } else {
                widthFactor.coerceIn(0.25f, 4f)
            }
            textPaint.textScaleX = stretch
            canvas.save()
            canvas.rotate(rotDeg, sx, sy)
            for ((i, line) in lines.withIndex()) {
                val ly = sy + dy + i * lineHeight
                canvas.drawText(line, sx, ly, textPaint)
            }
            canvas.restore()
        }
    }

    /** 按 \n 拆行、按片段拆分，结果与模型同生命周期（见 [richLineCache]）。 */
    private fun splitRichLines(text: TextEntity): List<List<TextRun>> {
        val lines = ArrayList<List<TextRun>>()
        var cur = ArrayList<TextRun>()
        for (r in text.runs) {
            val parts = r.text.split('\n')
            for ((idx, part) in parts.withIndex()) {
                if (idx > 0) {
                    lines.add(cur)
                    cur = ArrayList()
                }
                if (part.isNotEmpty()) cur.add(r.copy(text = part))
            }
        }
        lines.add(cur)
        return lines
    }

    /**
     * MTEXT 富文本绘制：按片段依次测量并绘制，保留粗体/斜体/颜色/相对字高。
     * 多行按 \n 拆分，对齐按整行总宽计算。
     */
    private fun drawRichText(
        canvas: Canvas,
        m: DrawingModel,
        text: TextEntity,
        sx: Float,
        sy: Float,
        size: Float,
        dy: Float,
        lineHeight: Float,
        rotDeg: Float,
    ) {
        val lines = richLineCache.getOrPut(text) { splitRichLines(text) }
        val base = resolveTypeface(text) ?: fallbackTypeface
        val alignOffset = when (text.align) {
            1 -> 0.5f
            2 -> 1f
            else -> 0f
        }
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textScaleX = 1f
        textPaint.textSkewX = if (text.obliqueSkew.isFinite()) text.obliqueSkew else 0f
        canvas.save()
        canvas.rotate(rotDeg, sx, sy)
        for ((li, line) in lines.withIndex()) {
            if (line.isEmpty()) continue
            val ly = sy + dy + li * lineHeight
            val widths = FloatArray(line.size)
            var totalW = 0f
            for ((ri, r) in line.withIndex()) {
                textPaint.typeface = styledTypeface(base, r.bold, r.italic)
                textPaint.textSize = size * (if (r.heightScale > 0f) r.heightScale else 1f)
                widths[ri] = textPaint.measureText(r.text)
                totalW += widths[ri]
            }
            var x = sx - totalW * alignOffset
            for ((ri, r) in line.withIndex()) {
                textPaint.color = when {
                    r.colorIndex == 0 -> textColor(m, text)
                    isTrueColor(r.colorIndex) -> 0xFF000000.toInt() or trueColorRgb(r.colorIndex)
                    else -> displayColor(r.colorIndex)
                }
                textPaint.typeface = styledTypeface(base, r.bold, r.italic)
                canvas.drawText(r.text, x, ly, textPaint)
                x += widths[ri]
            }
        }
        canvas.restore()
    }

    /** 在基础字族上叠加粗体/斜体样式；基础为空时返回 null 走系统兜底。 */
    private fun styledTypeface(base: Typeface?, bold: Boolean, italic: Boolean): Typeface? {
        if (base == null) return null
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }

    /**
     * 已导入 SHX 形文件的本体笔画绘制（屏幕坐标）。
     * 返回 false 表示未命中 SHX，调用方回退到 TrueType 替换字体。
     */
    private fun drawShxText(
        canvas: Canvas,
        m: DrawingModel,
        text: TextEntity,
        sx: Float,
        sy: Float,
        size: Float,
        dy: Float,
        lineHeight: Float,
        scale: Float,
        widthFactor: Float,
        rotDeg: Float,
    ): Boolean {
        val font = ShxFonts.get(text.fontFile) ?: return false
        val big = if (text.bigFontFile.isNotEmpty()) ShxFonts.get(text.bigFontFile) else ShxFonts.bigFontFor(text.fontFile)
        val color = textColor(m, text)
        linePaint.color = color
        linePaint.strokeWidth = max(0.8f, size * 0.07f)
        canvas.save()
        canvas.rotate(rotDeg, sx, sy)
        val lines = text.content.split('\n')
        for ((i, line) in lines.withIndex()) {
            val run = font.measure(line, size, big, widthFactor) ?: continue
            val stretch = if (text.fitWidth > 0f && run.advance > 0f) {
                (text.fitWidth * scale / run.advance).coerceIn(0.25f, 4f)
            } else {
                widthFactor.coerceIn(0.25f, 4f)
            }
            val alignOffset = when (text.align) {
                1 -> -run.advance / 2f
                2 -> -run.advance
                else -> 0f
            }
            canvas.save()
            canvas.translate(sx + alignOffset, sy + dy + i * lineHeight)
            // 字形坐标为 y 向上，画布 y 向下：翻转后按笔画绘制
            canvas.scale(stretch, -1f)
            canvas.skew(if (text.obliqueSkew.isFinite()) text.obliqueSkew else 0f, 0f)
            for (glyph in run.glyphs) {
                for (poly in glyph.strokes) {
                    if (poly.size < 4) continue
                    shxPath.reset()
                    shxPath.moveTo(poly[0], poly[1])
                    var k = 2
                    while (k + 1 < poly.size) {
                        shxPath.lineTo(poly[k], poly[k + 1])
                        k += 2
                    }
                    canvas.drawPath(shxPath, linePaint)
                }
            }
            canvas.restore()
        }
        canvas.restore()
        return true
    }

    /** 当前帧批注红：深色底亮红 / 白底深红，保证两种画布下都醒目。 */
    private fun markupColor(): Int =
        if (canvasMode == CANVAS_WHITE) MARKUP_RED_DEEP else MARKUP_RED

    /** 批注几何（圈选 / 箭头 / 画笔）在世界坐标绘制（画布已 concat 视图矩阵）。 */
    private fun drawAnnotationsWorld(canvas: Canvas, scale: Float) {
        val layer = annotations ?: return
        val color = markupColor()
        annotationPaint.color = color
        annotationPaint.strokeWidth = 2f / scale
        val preview = layer.preview
        for (a in layer.items) drawAnnotationShape(canvas, a, scale)
        if (preview != null) {
            annotationPaint.alpha = 160
            drawAnnotationShape(canvas, preview, scale)
            annotationPaint.alpha = 255
        }
    }

    private fun drawAnnotationShape(canvas: Canvas, a: Annotation, scale: Float) {
        val p = a.points
        when (a.type) {
            Annotation.TYPE_CIRCLE -> if (p.size >= 4) {
                canvas.drawOval(p[0] - p[2], p[1] - p[3], p[0] + p[2], p[1] + p[3], annotationPaint)
            }
            Annotation.TYPE_ARROW -> if (p.size >= 4) {
                canvas.drawLine(p[0], p[1], p[2], p[3], annotationPaint)
                // 箭头头部：两短线 ±25°，长度随缩放恒为屏幕 12px
                val dx = p[2] - p[0]
                val dy = p[3] - p[1]
                val len = kotlin.math.sqrt(dx * dx + dy * dy)
                if (len > 0f) {
                    val ux = dx / len
                    val uy = dy / len
                    val head = 12f / scale
                    for (deg in intArrayOf(155, 205)) {
                        val rad = Math.toRadians(deg.toDouble())
                        val hx = ux * kotlin.math.cos(rad.toFloat()) - uy * kotlin.math.sin(rad.toFloat())
                        val hy = ux * kotlin.math.sin(rad.toFloat()) + uy * kotlin.math.cos(rad.toFloat())
                        canvas.drawLine(p[2], p[3], p[2] + hx * head, p[3] + hy * head, annotationPaint)
                    }
                }
            }
            Annotation.TYPE_INK -> if (p.size >= 4) {
                annotationPath.reset()
                annotationPath.moveTo(p[0], p[1])
                var i = 2
                while (i + 1 < p.size) {
                    annotationPath.lineTo(p[i], p[i + 1])
                    i += 2
                }
                canvas.drawPath(annotationPath, annotationPaint)
            }
        }
    }

    /** 批注文字在屏幕坐标绘制（避免 Y 翻转镜像），字高随缩放。 */
    private fun drawAnnotationsText(canvas: Canvas, scale: Float) {
        val layer = annotations ?: return
        annotationTextPaint.color = markupColor()
        val preview = layer.preview
        for (a in layer.items) {
            if (a.type == Annotation.TYPE_TEXT) drawAnnotationText(canvas, a, scale)
        }
        if (preview != null && preview.type == Annotation.TYPE_TEXT) {
            drawAnnotationText(canvas, preview, scale)
        }
    }

    private fun drawAnnotationText(canvas: Canvas, a: Annotation, scale: Float) {
        val p = a.points
        if (p.size < 2) return
        viewMatrix.worldToScreen(p[0], p[1], scratch)
        val h = a.height * scale
        annotationTextPaint.textSize = if (h.isFinite() && h > 0f) h else 16f
        canvas.drawText(a.text, scratch[0], scratch[1], annotationTextPaint)
    }

    /**
     * 对比层：把第二张图纸按包围盒中心对齐后，以固定强调色叠加渲染。
     * 只画几何（不含文字），避免与主图文字混淆；R-tree 按模型引用缓存。
     */
    private fun drawCompareWorld(canvas: Canvas, scale: Float) {
        val cm = compareModel ?: return
        if (!compareVisible) return
        val cg = cm.geometry
        if (cg.entityCount == 0) return
        if (compareBuiltFor !== cm) {
            compareRtree = RTree.build({ i -> cg.boundsOf(i) }, cg.entityCount)
            compareBuiltFor = cm
        }
        val rt = compareRtree ?: return
        val rect = viewMatrix.visibleWorldRect()
        val viewBox = BoundingBox(
            rect[0] - compareOffsetX, rect[1] - compareOffsetY,
            rect[2] - compareOffsetX, rect[3] - compareOffsetY,
        )
        compareVisibleScratch.clear()
        rt.queryVisible(viewBox, compareVisibleScratch)
        if (compareVisibleScratch.isEmpty()) return
        val visible = compareVisibleScratch

        val tint = if (canvasMode == CANVAS_WHITE) COMPARE_BLUE_DEEP else COMPARE_BLUE
        val savedLine = linePaint.color
        val savedFill = fillPaint.color
        val savedEffect = linePaint.pathEffect
        val savedWidth = linePaint.strokeWidth
        linePaint.color = tint
        fillPaint.color = tint
        linePaint.strokeWidth = 1f / scale
        linePaint.pathEffect = null

        canvas.save()
        canvas.translate(compareOffsetX, compareOffsetY)
        for (e in visible) {
            val type = cg.typeOf(e)
            if (!isBaseEntity(type)) continue
            buildEntityPath(entityPath, cg, e)
            if (type == EntityType.SOLID) canvas.drawPath(entityPath, fillPaint)
            canvas.drawPath(entityPath, linePaint)
        }
        canvas.restore()

        linePaint.color = savedLine
        fillPaint.color = savedFill
        linePaint.pathEffect = savedEffect
        linePaint.strokeWidth = savedWidth
    }

    /** 文字搜索高亮：目标文字外扩红色虚线框（屏幕坐标，线宽恒定）。 */
    private fun drawSearchHighlight(canvas: Canvas, scale: Float) {
        val r = searchHighlight ?: return
        if (r.size < 4) return
        val tl = scratch
        val br = scratch2
        viewMatrix.worldToScreen(r[0], r[1], tl)
        viewMatrix.worldToScreen(r[2], r[3], br)
        highlightPaint.color = markupColor()
        highlightPaint.strokeWidth = 2f
        canvas.drawRect(
            minOf(tl[0], br[0]) - 4f,
            minOf(tl[1], br[1]) - 4f,
            maxOf(tl[0], br[0]) + 4f,
            maxOf(tl[1], br[1]) + 4f,
            highlightPaint,
        )
    }

    private fun drawOverlayWorld(canvas: Canvas, scale: Float) {
        val ov = overlay ?: return
        // NONE 模式（普通看图）绝不绘制取点标记：避免点击画布残留杂色圆点
        if (ov.mode == MeasureOverlay.Mode.NONE) return
        if (ov.mode == MeasureOverlay.Mode.INSPECT || ov.mode == MeasureOverlay.Mode.DIAMETER) {
            drawSelection(canvas, scale)
            return
        }
        overlayLinePaint.strokeWidth = 2f / scale

        if (ov.mode == MeasureOverlay.Mode.DISTANCE) {
            if (ov.hasReference) {
                canvas.drawCircle(ov.referenceX, ov.referenceY, 4f / scale, overlayPointPaint)
            }
            if (ov.selection >= 0) {
                canvas.drawLine(ov.referenceX, ov.referenceY, ov.targetX, ov.targetY, overlayLinePaint)
                canvas.drawCircle(ov.targetX, ov.targetY, 4f / scale, overlayPointPaint)
            }
            drawSnapMarker(canvas, ov, scale)
            return
        }

        val pts = ov.points
        if (pts.size >= 2) {
            overlayPath.reset()
            var i = 0
            while (i + 1 < pts.size) {
                val x = pts[i]
                val y = pts[i + 1]
                if (i == 0) overlayPath.moveTo(x, y) else overlayPath.lineTo(x, y)
                canvas.drawCircle(x, y, 3f / scale, overlayPointPaint)
                i += 2
            }
            // 面积圈定 / 已闭合折线：闭合路径并填充，直观呈现圈选范围
            if ((ov.mode == MeasureOverlay.Mode.AREA || ov.closed) && pts.size >= 6) {
                overlayPath.close()
                canvas.drawPath(overlayPath, overlayFillPaint)
            }
            canvas.drawPath(overlayPath, overlayLinePaint)
            // 闭合后强调首点（圈定完成标记）
            if (ov.closed && pts.size >= 6) {
                canvas.drawCircle(pts[0], pts[1], 5f / scale, overlayPointPaint)
            }
        }
        drawSnapMarker(canvas, ov, scale)
    }

    /** 对象捕捉标记：屏幕恒定大小的十字 + 圆环，提示当前吸附点。 */
    private fun drawSnapMarker(canvas: Canvas, ov: MeasureOverlay, scale: Float) {
        val s = ov.snap ?: return
        val r = 6f / scale
        canvas.drawLine(s.x - r, s.y, s.x + r, s.y, overlayLinePaint)
        canvas.drawLine(s.x, s.y - r, s.x, s.y + r, overlayLinePaint)
        canvas.drawCircle(s.x, s.y, r, overlayLinePaint)
    }

    private fun drawOverlayLabel(canvas: Canvas, width: Int) {
        val ov = overlay ?: return
        val label = ov.label ?: return
        val tw = overlayLabelTextPaint.measureText(label)
        val lx = (width - tw) / 2f
        val ly = 56f
        canvas.drawRect(lx - 8f, ly - 18f, lx + tw + 8f, ly + 6f, overlayLabelBgPaint)
        canvas.drawText(label, lx, ly, overlayLabelTextPaint)
    }

    /** 属性选中：品牌蓝重绘实体 + 半透明填充 + 包围盒（ADR-013）。 */
    private fun drawSelection(canvas: Canvas, scale: Float) {
        val ov = overlay ?: return
        val idx = ov.selection
        if (idx < 0) return
        val g = snapshot?.model?.geometry ?: return
        if (idx >= g.entityCount) return

        selectionStrokePaint.strokeWidth = 2f / scale
        entityPath.reset()
        buildEntityPath(entityPath, g, idx)
        canvas.drawPath(entityPath, selectionFillPaint)
        canvas.drawPath(entityPath, selectionStrokePaint)

        val b = g.boundsOf(idx)
        canvas.drawRect(b.minX, b.minY, b.maxX, b.maxY, selectionStrokePaint)
    }

    /** 世界坐标点 → 最近实体（ADR-013）。 */
    fun pick(x: Float, y: Float, tol: Float): HitTester.PickResult? {
        val s = snapshot ?: return null
        return HitTester.pick(s.model.geometry, x, y, tol, s.rtree)
    }

    /** 对象捕捉：世界坐标点附近找端点 / 中点 / 交点 / 圆心，返回最近候选。 */
    fun snap(x: Float, y: Float, tol: Float): MeasureMath.SnapCandidate? {
        val s = snapshot ?: return null
        return MeasureMath.snapPoint(s.model.geometry, x, y, tol, s.rtree)
    }

    /** 构建实体路径；返回是否需要填充。 */
    private fun buildEntityPath(path: Path, g: GeometryModel, entityIndex: Int): Boolean {
        val type = g.typeOf(entityIndex)
        val offset = g.entityOffsets[entityIndex]
        val count = g.entityCounts[entityIndex]
        if (count <= 0) return false
        val verts = g.vertices
        path.moveTo(verts[offset], verts[offset + 1])
        var i = 1
        while (i < count) {
            path.lineTo(verts[offset + i * 2], verts[offset + i * 2 + 1])
            i++
        }
        return when (type) {
            EntityType.CIRCLE, EntityType.ELLIPSE -> {
                path.close()
                false
            }
            EntityType.SOLID -> {
                path.close()
                true
            }
            else -> false
        }
    }

    companion object {
        /** 画布底色模式：专业深色（查看固定，浩辰 CAD 风格）/ 白底（仅 PDF 导出）。 */
        const val CANVAS_WHITE = 0
        const val CANVAS_SLATE = 1

        /** 专业深色画布底色 RGB(32,40,48)。 */
        const val BG_SLATE = 0xFF202830.toInt()

        /** 网格目标屏幕间距（px），步长按 1-2-5 序列自适应。 */
        private const val GRID_TARGET_PX = 40f

        /** 单帧网格线数上限：超过则加倍步长抽稀，保证渲染线程帧率。 */
        private const val MAX_GRID_LINES = 400f

        /** 次网格 / 主网格颜色（白色低透明度叠加在深色底上）。 */
        private const val GRID_MINOR = 0x14FFFFFF
        private const val GRID_MAJOR = 0x26FFFFFF

        /** 品牌墨色双档（墨黑体系）：白底图纸用墨黑，深色底图纸用亮墨灰，保证测量叠层在两种底色下均可读 */
        const val BRAND_INK_DEEP = 0xFF1F2329.toInt()
        const val BRAND_INK_LIGHT = 0xFFC9CDD4.toInt()

        /** 墨线中性色：ACI 7（白）反相后的默认线条色 */
        const val INK = 0xFF1F2329.toInt()

        /** 虚线 LOD 阈值：屏幕上一个虚线周期小于该像素数时按实线绘制。 */
        private const val MIN_DASH_PX = 4f

        /** 快速模式 LOD：实体屏幕尺寸小于该像素数时跳过。 */
        private const val FAST_MIN_SCREEN_SIZE = 0.75f

        /** 文字最小屏幕尺寸（px）：缩远时兜底，避免标注整批消失。 */
        private const val MIN_TEXT_SCREEN_PX = 4f

        /** 审图批注红：深色底亮红 / 白底深红。 */
        private const val MARKUP_RED = 0xFFFF5C5C.toInt()
        private const val MARKUP_RED_DEEP = 0xFFE03E3E.toInt()

        /** 图纸对比强调色：深色底亮青 / 白底深蓝，与主图墨线及批注红区分。 */
        private const val COMPARE_BLUE = 0xFF35C4FF.toInt()
        private const val COMPARE_BLUE_DEEP = 0xFF0066CC.toInt()

        /** 标准 ACI 调色板：1-9 基准色，10-249 按 24 色相 × 明度/饱和度档位，250-255 灰阶（白底导出用）。 */
        private val ACI: IntArray = buildAciPalette()

        /** 深色底调色板：低亮度颜色向白色提亮，保证深色画布上线条清晰可读（查看用）。 */
        private val ACI_DARK: IntArray = IntArray(256) { i -> if (i in 1..255) brightenForDark(ACI[i]) else 0 }

        /** 深色底可读性阈值：相对亮度低于该值的颜色按比例向白色提亮。 */
        private const val DARK_LUM_THRESHOLD = 0.30f

        /** 深色底最大提亮幅度（向白色的混合比例）。 */
        private const val DARK_LIFT = 0.65f

        /** 低亮度颜色向白色混合提亮：混合比例与亮度缺口成正比，亮色保持原样。 */
        private fun brightenForDark(color: Int): Int {
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            val lum = relativeLuminance(r, g, b)
            if (lum >= DARK_LUM_THRESHOLD) return color
            val t = ((DARK_LUM_THRESHOLD - lum) / DARK_LUM_THRESHOLD) * DARK_LIFT
            fun lift(c: Int): Int = (c + t * (255 - c)).toInt().coerceIn(0, 255)
            return 0xFF000000.toInt() or (lift(r) shl 16) or (lift(g) shl 8) or lift(b)
        }

        /** sRGB 相对亮度（WCAG 公式）。 */
        private fun relativeLuminance(r: Int, g: Int, b: Int): Float {
            fun linear(c: Int): Float {
                val s = c / 255f
                return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
            }
            return 0.2126f * linear(r) + 0.7152f * linear(g) + 0.0722f * linear(b)
        }

        private fun buildAciPalette(): IntArray {
            val p = IntArray(256)
            p[1] = 0xFFFF0000.toInt()
            p[2] = 0xFFFFFF00.toInt()
            p[3] = 0xFF00FF00.toInt()
            p[4] = 0xFF00FFFF.toInt()
            p[5] = 0xFF0000FF.toInt()
            p[6] = 0xFFFF00FF.toInt()
            p[8] = 0xFF808080.toInt()
            p[9] = 0xFFC0C0C0.toInt()
            for (aci in 10..249) {
                val i = (aci - 10) % 10
                val hue = ((aci - 10) / 10) * 15f
                val (sat, value) = if (i < 5) {
                    1f to 1f - 0.2f * i
                } else {
                    0.5f to 1f - 0.2f * (i - 5)
                }
                p[aci] = Color.HSVToColor(floatArrayOf(hue, sat, value))
            }
            p[250] = 0xFF333333.toInt()
            p[251] = 0xFF515151.toInt()
            p[252] = 0xFF696969.toInt()
            p[253] = 0xFF828282.toInt()
            p[254] = 0xFFBEBEBE.toInt()
            p[255] = 0xFFFFFFFF.toInt()
            return p
        }
    }
}

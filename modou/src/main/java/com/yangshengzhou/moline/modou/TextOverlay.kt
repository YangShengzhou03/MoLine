package com.yangshengzhou.moline.modou

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.TextEntity
import kotlin.math.abs
import kotlin.math.max

/** 文字外观来源：颜色与字体由上层决定（Moline 侧沿用 ACI 规则与字体替换表）。 */
interface ModouTextStyle {
    fun colorOf(text: TextEntity): Int

    fun typefaceOf(text: TextEntity): Typeface? = null
}

/**
 * 文字层（"笔锋 Nib" 的过渡实现）：**离屏栅格缓存 + 位图复用**。
 *
 * 为什么不用"每次相机变化直绘一帧"：图纸里的文字虽然比线段少，但拖动时每帧都要在 UI 线程
 * 跑上千次 `measureText`+`drawText`，跟 GL 线程抢主线程，手感立刻变粘。
 *
 * 现在的策略（也是竞品显示列表的做法）：
 * 1. 相机不动 → 位图原样复用；
 * 2. 平移 → 只把位图整体位移贴上去（一次 drawBitmap，几乎不花时间）；
 * 3. 缩放 → 先按比例缩放贴旧位图（略糊但丝滑），相机停下后再重新栅格化成清晰的；
 * 4. 重新栅格化只在"停手 90ms 后"发生，且有 66ms 节流；拖动/捏合进行中不重画文字，
 *    只有纯平移拖出视口很远（边缘缺字）才中途补一次（320ms 节流）。
 */
class ModouTextOverlay(context: Context) : View(context) {

    private var model: DrawingModel? = null
    private var camera: ModouCamera? = null
    private var style: ModouTextStyle? = null
    private var grid: SpatialGrid? = null
    private var hiddenLayers: Set<Int> = emptySet()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
        isSubpixelText = true
    }
    private val blitPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** 单笔画字的画笔：细线、圆角接头，1px 也清楚。 */
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
        isSubpixelText = true
    }
    private val strokePath = Path()
    private val strokeMatrix = Matrix()
    private val defaultTypeface: Typeface = Typeface.SANS_SERIF
    private val cells = IntBag(64)
    private val rect = DoubleArray(4)

    /**
     * 屏幕空间字号下限/上限：太小看不见、太大没必要逐字画。
     *
     * 下限取 3.6px 而不是 2.2px：小于这个尺寸时位图字形只剩几颗灰点，
     * 一屏几千条标注会糊成一片"脏点"，比不画更难看（ODA / HiCAD 也是
     * 到某个体量就整条不再出字，靠缩放才显示）。放大到能看清时自然重画。
     */
    private val minTextPx = 3.6f
    private val maxTextPx = 900f

    // ---- 栅格缓存状态 ----
    private var cache: Bitmap? = null
    private var cacheCanvas: Canvas? = null
    private var cacheValid = false
    private var cacheScale = 0.0
    private var cacheOriginX = 0.0
    private var cacheOriginY = 0.0
    private var lastRasterNanos = 0L
    private var lastDrawNanos = 0L
    private var idleRasterPosted = false

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    fun bind(model: DrawingModel, camera: ModouCamera, style: ModouTextStyle) {
        this.model = model
        this.camera = camera
        this.style = style
        val texts = model.geometry.textEntities
        if (texts.isEmpty()) {
            grid = null
        } else {
            val b = model.bounds
            val g = SpatialGrid(
                minX = if (b.isEmpty) -1000.0 else b.minX.toDouble(),
                minY = if (b.isEmpty) -1000.0 else b.minY.toDouble(),
                maxX = if (b.isEmpty) 1000.0 else b.maxX.toDouble(),
                maxY = if (b.isEmpty) 1000.0 else b.maxY.toDouble(),
                cellsX = 32,
                cellsY = 32,
            )
            g.build(texts.size) { i ->
                val t = texts[i]
                val h = max(t.height, 0.001f).toDouble()
                doubleArrayOf(
                    t.insertX - h,
                    t.insertY - h,
                    t.insertX + h,
                    t.insertY + h,
                )
            }
            grid = g
        }
        cacheValid = false
        invalidate()
    }

    fun setHiddenLayers(hidden: Set<Int>) {
        if (hidden == hiddenLayers) return
        hiddenLayers = hidden
        cacheValid = false
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        releaseCache()
        cacheValid = false
    }

    override fun onDetachedFromWindow() {
        releaseCache()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val m = model ?: return
        val cam = camera ?: return
        val texts = m.geometry.textEntities
        if (texts.isEmpty() || grid == null) return
        val scale = cam.scale
        if (!scale.isFinite() || scale <= 0.0) return
        if (width <= 0 || height <= 0) return

        val now = System.nanoTime()
        val gap = if (lastDrawNanos == 0L) Long.MAX_VALUE else now - lastDrawNanos
        val idle = gap > IDLE_RASTER_NANOS
        // 连续帧（拖动/捏合/惯性）约 16ms 一帧；穿插超过 50ms 说明手停了
        val interacting = gap < INTERACT_GAP_NANOS
        lastDrawNanos = now

        // 1) 有缓存：先贴上去（平移零成本，缩放按比例缩）
        if (cacheValid && cache != null && cacheScale > 0.0) {
            val k = (scale / cacheScale).toFloat()
            if (k.isFinite() && k > 0f) {
                val dx = ((cacheOriginX - cam.originX) * cacheScale).toFloat()
                val dy = ((cam.originY - cacheOriginY) * cacheScale).toFloat()

                // 2) 判断是否值得重新栅格化：糊了（缩放变化大）或贴出去太多（边缘会缺字）
                val blurry = k < 0.7f || k > 1.4f
                val dxPx = abs(k * dx)
                val dyPx = abs(k * dy)
                val drifted = dxPx > width * 0.12f || dyPx > height * 0.12f
                // 手势进行中只贴旧位图（拖动零成本、缩放略糊），不重画几千条文字，
                // 否则每秒十几次栅格化会卡死主线程，拖动明显跟不上手；
                // 停手 92ms 后的空闲帧会自动重画清晰。纯平移拖出视口很远时补一次，避免整屏缺字。
                val farOut = !blurry && (dxPx > width * 0.85f || dyPx > height * 0.85f)
                val needRaster = if (interacting) {
                    farOut
                } else {
                    // 纯平移时位图按 1:1 位移贴上去依然清晰，只有缩放变糊或漂移超界才值得重画
                    blurry || drifted
                }
                val minInterval = if (interacting) {
                    INTERACT_RASTER_INTERVAL_NANOS
                } else {
                    RASTER_MIN_INTERVAL_NANOS
                }
                if (needRaster && now - lastRasterNanos >= minInterval) {
                    rasterize(texts, cam)
                    canvas.drawBitmap(cache!!, 0f, 0f, null)
                } else if (k != 1f) {
                    canvas.save()
                    canvas.scale(k, k)
                    canvas.drawBitmap(cache!!, dx, dy, blitPaint)
                    canvas.restore()
                } else {
                    canvas.drawBitmap(cache!!, dx, dy, blitPaint)
                }
                if (!idle) scheduleIdleRaster()
                return
            }
        }

        // 3) 没有缓存（或空闲超时）：栅格化一次
        rasterize(texts, cam)
        canvas.drawBitmap(cache!!, 0f, 0f, null)
        if (!idle) scheduleIdleRaster()
    }

    /** 停手 90ms 后再来一帧，把"缩放时糊掉的位图"换成清晰的。 */
    private fun scheduleIdleRaster() {
        if (idleRasterPosted) return
        idleRasterPosted = true
        postDelayed({
            idleRasterPosted = false
            invalidate()
        }, 92L)
    }

    /** 把当前视口内的文字画进离屏位图，并记下当时的相机状态。 */
    private fun rasterize(texts: List<TextEntity>, cam: ModouCamera) {
        val bmp = ensureCache() ?: return
        val cv = cacheCanvas ?: return
        cv.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
        val scale = cam.scale
        val g = grid ?: return
        cam.visibleRect(rect)
        val margin = (maxTextPx / scale)
        g.query(rect[0] - margin, rect[1] - margin, rect[2] + margin, rect[3] + margin, cells)

        var drawn = 0
        for (i in 0 until cells.size) {
            val t = texts[cells.data[i]]
            if (hiddenLayers.isNotEmpty() && t.layerIndex in hiddenLayers) continue
            val px = (t.height.toDouble() * scale).toFloat()
            if (px < minTextPx || px > maxTextPx) continue
            val sx = cam.screenX(t.insertX.toDouble())
            val sy = cam.screenY(t.insertY.toDouble())
            if (sx < -400f || sx > width + 400f || sy < -400f || sy > height + 400f) continue
            if (t.content.isEmpty()) continue

            // SHX 笔画字：直接画折线，不走位图。小字不再糊成灰点，放大也不会被位图拉伸。
            if (NibFonts.isStrokeFont(t)) {
                drawStrokeText(cv, t, px, scale, sx, sy)
                if (++drawn >= MAX_TEXTS_PER_FRAME) break
                continue
            }

            paint.textSize = px
            paint.typeface = style?.typefaceOf(t) ?: NibFonts.typefaceOf(t) ?: defaultTypeface
            paint.color = style?.colorOf(t) ?: 0xFF1F2329.toInt()

            cv.save()
            cv.translate(sx, sy)
            if (t.rotation != 0f) {
                // 图纸坐标系 Y 向上、屏幕 Y 向下：角度取反
                cv.rotate(-t.rotation * 180f / Math.PI.toFloat())
            }
            val widthFactor = if (t.widthFactor > 0.01f) t.widthFactor else 1f
            cv.scale(widthFactor, 1f)
            if (t.obliqueSkew != 0f) cv.skew(t.obliqueSkew, 0f)

            val lines = if (t.content.indexOf('\n') >= 0) t.content.split('\n') else null
            val firstLine = lines?.firstOrNull() ?: t.content
            val lineWidth = paint.measureText(firstLine)
            if (t.fitWidth > 0f && lineWidth > 0f) {
                val target = (t.fitWidth.toDouble() * scale).toFloat()
                cv.scale(target / lineWidth, 1f)
            }

            val dx = when (t.align) {
                1 -> -paint.measureText(firstLine) * 0.5f
                2 -> -paint.measureText(firstLine)
                else -> 0f
            }
            val dy = when (t.verticalAlign) {
                1 -> -paint.descent()
                2 -> -(paint.ascent() + paint.descent()) * 0.5f
                3 -> -paint.ascent()
                else -> 0f
            }

            if (lines == null || lines.size == 1) {
                cv.drawText(t.content, dx, dy, paint)
            } else {
                var y = dy
                val lineStep = px * 1.35f
                for (line in lines) {
                    val lx = when (t.align) {
                        1 -> -paint.measureText(line) * 0.5f
                        2 -> -paint.measureText(line)
                        else -> 0f
                    }
                    cv.drawText(line, lx, y, paint)
                    y += lineStep
                }
            }
            cv.restore()

            if (++drawn >= MAX_TEXTS_PER_FRAME) break
        }

        cacheScale = scale
        cacheOriginX = cam.originX
        cacheOriginY = cam.originY
        cacheValid = true
        lastRasterNanos = System.nanoTime()
        if (bmp.isRecycled) cacheValid = false
    }

    /**
     * SHX 笔画字的绘制：把字形折线按"字高 = 世界高度 × 缩放"的比例变换到屏幕，
     * 用固定 0.8–2.4px 的细线描一遍。旋转 / 倾斜 / 宽度因子 / 多行 / 对齐都按图纸语义处理。
     */
    private fun drawStrokeText(
        cv: Canvas,
        t: TextEntity,
        px: Float,
        viewScale: Double,
        sx: Float,
        sy: Float,
    ) {
        val unit = px / HersheyStroke.CAP_UNITS
        if (unit <= 0f) return
        val wf = if (t.widthFactor > 0.01f) t.widthFactor else 1f
        val lines = if (t.content.indexOf('\n') >= 0) t.content.split('\n') else null
        val first = lines?.firstOrNull() ?: t.content

        var kx = unit * wf
        val advance = HersheyStroke.width(first) * kx
        if (t.fitWidth > 0f && advance > 0f) {
            kx *= (t.fitWidth.toDouble() * viewScale).toFloat() / advance
        }
        val dyUnits = when (t.verticalAlign) {
            1 -> -HersheyStroke.DESCENT_UNITS
            2 -> HersheyStroke.CAP_UNITS * 0.5f
            3 -> HersheyStroke.CAP_UNITS
            else -> 0f
        }

        strokePaint.color = style?.colorOf(t) ?: 0xFF1F2329.toInt()
        strokePaint.strokeWidth = (px * 0.05f).coerceIn(0.8f, 2.4f)

        cv.save()
        cv.translate(sx, sy)
        if (t.rotation != 0f) cv.rotate(-t.rotation * 180f / Math.PI.toFloat())
        if (t.obliqueSkew != 0f) cv.skew(t.obliqueSkew, 0f)

        var lineIndex = 0
        for (line in lines ?: listOf(t.content)) {
            if (line.isNotEmpty()) {
                strokePath.reset()
                HersheyStroke.appendLine(strokePath, line)
                val dxUnits = when (t.align) {
                    1 -> -HersheyStroke.width(line) * 0.5f
                    2 -> -HersheyStroke.width(line)
                    else -> 0f
                }
                strokeMatrix.reset()
                strokeMatrix.setScale(kx, unit)
                strokeMatrix.postTranslate(
                    dxUnits * kx,
                    dyUnits * unit + lineIndex * LINE_STEP_UNITS * unit,
                )
                strokePath.transform(strokeMatrix)
                cv.drawPath(strokePath, strokePaint)
            }
            lineIndex++
        }
        cv.restore()
    }

    private fun ensureCache(): Bitmap? {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return null
        val existing = cache
        if (existing != null && existing.width == w && existing.height == h && !existing.isRecycled) {
            return existing
        }
        releaseCache()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        cache = bmp
        cacheCanvas = Canvas(bmp)
        return bmp
    }

    private fun releaseCache() {
        val bmp = cache
        cache = null
        cacheCanvas = null
        cacheValid = false
        if (bmp != null && !bmp.isRecycled) bmp.recycle()
    }

    private companion object {
        /** 单帧文字上限：极端图纸（十万条标注）时优先保证不掉帧。 */
        const val MAX_TEXTS_PER_FRAME = 4000

        /** 停手多久后认为"可以重新栅格化"（ns）。 */
        const val IDLE_RASTER_NANOS = 90_000_000L

        /** 两次栅格化之间的最短间隔（ns），防止拖动时每帧都重画文字。 */
        const val RASTER_MIN_INTERVAL_NANOS = 66_000_000L

        /** 手势进行中判定阈值（ns）：相邻两帧间隔小于它视为仍在拖动/捏合。 */
        const val INTERACT_GAP_NANOS = 50_000_000L

        /** 手势进行中拖出视口后补画文字的最短间隔（ns）。 */
        const val INTERACT_RASTER_INTERVAL_NANOS = 320_000_000L

        /** 笔画字多行的行距（单位数，相对字高 cap=21 的倍数）。 */
        const val LINE_STEP_UNITS = 1.35f * HersheyStroke.CAP_UNITS
    }
}

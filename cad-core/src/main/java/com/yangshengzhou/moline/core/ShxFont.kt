package com.yangshengzhou.moline.core

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * SHX（AutoCAD 形文件）解析结果：笔画多线段，字体原生单位。
 * 与 TrueType 字体不同，SHX 字形由单线笔画构成，需按矢量绘制。
 */
class ShxGlyph(
    val strokes: List<FloatArray>,
    val advance: Float,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY

    /** 等比缩放（字形按字体单位 → 图纸单位）。 */
    fun scaled(factor: Float): ShxGlyph = ShxGlyph(
        strokes.map { src -> FloatArray(src.size) { i -> src[i] * factor } },
        advance * factor,
        minX * factor, minY * factor, maxX * factor, maxY * factor,
    )

    /** 非等比缩放并平移（sx/sy 可不同，用于字宽因子）。 */
    fun scaledXY(sx: Float, sy: Float, dx: Float = 0f, dy: Float = 0f): ShxGlyph = ShxGlyph(
        strokes.map { src ->
            FloatArray(src.size) { i ->
                val v = src[i] * if (i % 2 == 0) sx else sy
                if (i % 2 == 0) v + dx else v + dy
            }
        },
        advance * sx + dx,
        minX * sx + dx, minY * sy + dy, maxX * sx + dx, maxY * sy + dy,
    )

    /** 平移到指定原点（用于子形插入）。 */
    fun translated(dx: Float, dy: Float): ShxGlyph = ShxGlyph(
        strokes.map { src ->
            val out = FloatArray(src.size)
            var i = 0
            while (i < src.size) {
                out[i] = src[i] + dx
                out[i + 1] = src[i + 1] + dy
                i += 2
            }
            out
        },
        advance + dx,
        minX + dx, minY + dy, maxX + dx, maxY + dy,
    )
}

/**
 * AutoCAD SHX 形文件解析器（shapes / bigfont / unifont）。
 *
 * 字形按需解析并缓存原生单位结果；[glyph]/[measure] 按目标字高缩放：
 * 西文以字体的 cap line（baseUp）为基准，汉字以实测墨迹高中位数为准，
 * 与 AutoCAD / HiCAD 的形文件排版一致。
 */
class ShxFont private constructor(
    val fontType: String,
    val info: String,
    val baseUp: Int,
    val baseDown: Int,
    val height: Int,
    val width: Int,
    private val data: Map<Int, ByteArray>,
) {
    private val glyphCache = HashMap<Int, ShxGlyph>()
    private val subshapeCache = HashMap<Int, ShxGlyph>()

    val isBigFont: Boolean get() = fontType == TYPE_BIGFONT

    fun hasChar(code: Int): Boolean = data.containsKey(code)

    /** 取字形并缩放到目标字高（图纸单位）；缺字返回 null。 */
    fun glyph(code: Int, targetHeight: Float): ShxGlyph? {
        if (code <= 0 || targetHeight <= 0f) return null
        val native = nativeGlyph(code) ?: return null
        val calib = calibration
        val factor = if (code > 127) {
            targetHeight * CJK_INK / max(0.2f, calib.cjkInk)
        } else {
            targetHeight / max(0.2f, calib.unit)
        }
        return native.scaled(factor)
    }

    /**
     * 文本串的笔画（用于测量/绘制）。
     * [big] 为大字体（汉字字形来源），[widthFactor] 为字宽因子；缺字按 0.6 字宽前进。
     */
    fun measure(text: String, targetHeight: Float, big: ShxFont? = null, widthFactor: Float = 1f): ShxRun? {
        if (text.isEmpty() || targetHeight <= 0f) return null
        val wf = if (widthFactor > 0f && widthFactor.isFinite()) widthFactor else 1f
        var pen = 0f
        val out = ArrayList<ShxGlyph>()
        for (ch in text) {
            if (ch == ' ' || ch == '\t') {
                pen += targetHeight * 0.5f * wf
                continue
            }
            val hit = resolveGlyph(ch, big)
            val native = hit?.let { it.font.nativeGlyph(it.code) }
            if (hit == null || native == null) {
                pen += targetHeight * 0.6f * wf
                continue
            }
            val calib = hit.font.calibration
            val u = if (hit.isCjk) {
                targetHeight * CJK_INK / max(0.2f, calib.cjkInk)
            } else {
                targetHeight / max(0.2f, calib.unit)
            }
            val sx = u * wf
            out.add(native.scaledXY(sx, u, pen, 0f))
            pen += native.advance * sx
        }
        if (out.isEmpty()) return null
        return ShxRun(out, pen)
    }

    /** 解析一段文字后用于绘制的字体标定缓存。 */
    private var calibrationCache: Calibration? = null
    private val calibration: Calibration
        get() {
            calibrationCache?.let { return it }
            val caps = ArrayList<Float>(8)
            for (ch in LATIN_PROBES) {
                val g = nativeGlyph(ch.code)
                if (g != null && g.height > 0.5f) caps.add(g.height)
            }
            val inks = ArrayList<Float>(CJK_PROBE_COUNT)
            val advs = ArrayList<Float>(CJK_PROBE_COUNT)
            for (ch in CJK_PROBES) {
                val code = gbkCode(ch) ?: continue
                val g = nativeGlyph(code) ?: continue
                if (g.height > 0.5f) { inks.add(g.height); advs.add(g.advance) }
            }
            val cap = median(caps) ?: heightSafe.toFloat()
            val value = Calibration(
                cap = cap,
                cjkInk = median(inks) ?: cap,
                cjkAdvance = median(advs) ?: cap,
                unit = if (baseUp > 1) baseUp.toFloat() else cap,
            )
            calibrationCache = value
            return value
        }

    /**
     * 取字符字形来源：西文恒取主字体；符号/带音标字符优先主字体、再大字体；
     * 汉字优先大字体（GBK 码），再主字体。与 AutoCAD 双字体规则一致。
     */
    private fun resolveGlyph(ch: Char, big: ShxFont?): GlyphRef? {
        val cp = ch.code
        if (cp < 128) return if (hasChar(cp)) GlyphRef(this, cp, false) else null
        val code = gbkCode(ch)
        if (!isCjk(ch)) {
            if (hasChar(cp)) return GlyphRef(this, cp, false)
            if (code != null && hasChar(code)) return GlyphRef(this, code, false)
            if (big != null && code != null && big.hasChar(code)) return GlyphRef(big, code, true)
            if (big != null && big.hasChar(cp)) return GlyphRef(big, cp, true)
            return null
        }
        if (big != null && code != null && big.hasChar(code)) return GlyphRef(big, code, true)
        if (code != null && hasChar(code)) return GlyphRef(this, code, true)
        if (hasChar(cp)) return GlyphRef(this, cp, true)
        if (big != null && big.hasChar(cp)) return GlyphRef(big, cp, true)
        return null
    }

    private class Calibration(
        val cap: Float,
        val cjkInk: Float,
        val cjkAdvance: Float,
        val unit: Float,
    )

    private class GlyphRef(val font: ShxFont, val code: Int, val isCjk: Boolean)

    private fun median(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private val heightSafe: Int get() = if (height > 0) height else 10

    private fun nativeGlyph(code: Int): ShxGlyph? {
        glyphCache[code]?.let { return it }
        val raw = data[code] ?: return null
        val bytecode = if (isBigFont && code > 255) stripBigFontPrefix(code, raw) else raw
        val glyph = parseShape(bytecode, initialPenDown = !isBigFont, flushEnd = true, depth = 0)
        glyphCache[code] = glyph
        return glyph
    }

    /** 扩展大字体（如 gbcbig）双字节字形的字节码自带字符码前缀，需剥离。 */
    private fun stripBigFontPrefix(code: Int, raw: ByteArray): ByteArray {
        val hi = (code shr 8) and 0xFF
        val lo = code and 0xFF
        if (raw.size >= 2 && (raw[0].toInt() and 0xFF) == hi && (raw[1].toInt() and 0xFF) == lo) {
            var s = 2
            if (s < raw.size && raw[s].toInt() == 0) s++
            return raw.copyOfRange(s, raw.size)
        }
        return raw
    }

    // ---------------------------------------------------------------- 解析

    private fun parseShape(bytecode: ByteArray, initialPenDown: Boolean, flushEnd: Boolean, depth: Int): ShxGlyph {
        val st = State()
        st.penDown = initialPenDown
        if (initialPenDown) {
            st.current.add(0f); st.current.add(0f)
        }
        var i = 0
        while (i < bytecode.size) {
            val b = bytecode[i].toInt() and 0xFF
            val next = if (b <= 15) {
                special(b, bytecode, i, st, depth)
            } else {
                st.pendingAdvance = false
                vector(b, st)
                i
            }
            i = next + 1
        }
        if (st.pendingAdvance) {
            st.hasAdvance = abs(st.cx) > EPS || !hasInk(st)
        }
        if (st.current.size > 2) st.polylines.add(st.current.toFloatArray())
        return buildGlyph(st)
    }

    private fun buildGlyph(st: State): ShxGlyph {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        val strokes = st.polylines.mapTo(ArrayList()) { it }
        for (poly in strokes) {
            var i = 0
            while (i < poly.size) {
                val x = poly[i]; val y = poly[i + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += 2
            }
        }
        if (minX > maxX) { minX = 0f; minY = 0f; maxX = 0f; maxY = 0f }
        return ShxGlyph(strokes, st.cx, minX, minY, maxX, maxY)
    }

    private fun hasInk(st: State): Boolean =
        st.current.size > 2 || st.polylines.any { it.size >= 4 }

    /** 矢量命令：高 4 位为长度，低 4 位为方向（16 方向）。 */
    private fun vector(b: Int, st: State) {
        val len = (b shr 4) and 0x0F
        val dir = b and 0x0F
        val d = direction(dir)
        st.cx += d[0] * len * st.scale
        st.cy += d[1] * len * st.scale
        if (st.penDown) {
            st.current.add(st.cx); st.current.add(st.cy)
        }
    }

    private fun special(cmd: Int, t: ByteArray, index: Int, st: State, depth: Int): Int {
        when (cmd) {
            0 -> { // 结束
                if (st.pendingAdvance) {
                    st.hasAdvance = abs(st.cx) > EPS || !hasInk(st)
                }
                if (flushEnd(st)) st.current = ArrayList()
                st.penDown = false
                return index
            }
            1 -> { // 落笔
                st.pendingAdvance = false
                if (!st.penDown) { st.current.add(st.cx); st.current.add(st.cy) }
                st.penDown = true
                return index
            }
            2 -> { // 抬笔并结束当前线
                st.penDown = false
                if (st.current.size > 2) st.polylines.add(st.current.toFloatArray())
                st.current = ArrayList()
                return index
            }
            3 -> { // 缩放除
                st.pendingAdvance = false
                if (index + 1 >= t.size) return index
                val divisor = (t[index + 1].toInt() and 0xFF).toFloat()
                if (divisor != 0f) st.scale /= divisor
                return index + 1
            }
            4 -> { // 缩放乘
                st.pendingAdvance = false
                if (index + 1 >= t.size) return index
                st.scale *= (t[index + 1].toInt() and 0xFF).toFloat()
                return index + 1
            }
            5 -> { // 位置入栈
                st.pendingAdvance = false
                if (st.stack.size < 4) st.stack.add(floatArrayOf(st.cx, st.cy))
                return index
            }
            6 -> { // 位置出栈
                st.pendingAdvance = false
                val p = st.stack.removeLastOrNull()
                if (p != null) { st.cx = p[0]; st.cy = p[1] }
                if (st.current.size > 2) st.polylines.add(st.current.toFloatArray())
                st.current = ArrayList()
                if (st.penDown) { st.current.add(st.cx); st.current.add(st.cy) }
                return index
            }
            7 -> { // 子形引用
                st.pendingAdvance = false
                return subshape(t, index, st, depth)
            }
            8 -> { // 单位移
                if (index + 2 >= t.size) return index
                val dx = t[index + 1].toInt()
                val dy = t[index + 2].toInt()
                st.cx += dx * st.scale
                st.cy += dy * st.scale
                if (st.penDown) { st.current.add(st.cx); st.current.add(st.cy) }
                else st.pendingAdvance = true
                return index + 2
            }
            9 -> { // 多位移（0,0 结束）
                var i = index
                while (i + 2 < t.size) {
                    val dx = t[i + 1].toInt()
                    val dy = t[i + 2].toInt()
                    if (dx == 0 && dy == 0) break
                    st.cx += dx * st.scale
                    st.cy += dy * st.scale
                    if (st.penDown) { st.current.add(st.cx); st.current.add(st.cy) }
                    else st.pendingAdvance = true
                    i += 2
                }
                return i
            }
            10 -> return octantArc(t, index, st)
            11 -> return fractionalArc(t, index, st)
            12 -> return bulgeArc(t, index, st, false)
            13 -> return bulgeArc(t, index, st, true)
            14 -> { // 竖排标记：横排时跳过后续命令
                st.pendingAdvance = false
                return if (skipVerticalFlag()) skipCode(t, index + 1) else index
            }
        }
        return index
    }

    private fun flushEnd(st: State): Boolean {
        if (st.current.size > 2) {
            st.polylines.add(st.current.toFloatArray())
            return true
        }
        return false
    }

    private fun skipVerticalFlag(): Boolean = when (fontType) {
        TYPE_BIGFONT -> !verticalDualMode
        else -> dualOrientation || orientation == ORIENT_HORIZONTAL
    }

    /** 子形引用（命令 7）。返回最后消耗的字节下标。 */
    private fun subshape(t: ByteArray, index: Int, st: State, depth: Int): Int {
        if (depth >= MAX_DEPTH) return index + 1
        var i = index + 1
        var startX = st.cx
        var startY = st.cy
        var subH = st.scale * baseUp
        var subW = subH
        var num: Int
        when (fontType) {
            TYPE_SHAPES -> {
                if (i >= t.size) return index
                num = t[i].toInt() and 0xFF
            }
            TYPE_BIGFONT -> {
                if (i >= t.size) return index
                if (verticalDualMode && (t[i].toInt() and 0xFF) == 0x8E) return i
                if (verticalDualMode && (t[i].toInt() and 0xFF) == 0x8F) return i + 1
                num = t[i].toInt() and 0xFF
                if (num == 0 && i + 2 < t.size) {
                    i++
                    num = ((t[i].toInt() and 0xFF) shl 8) or (t[i + 1].toInt() and 0xFF)
                    i += 2
                    if (i + 1 < t.size) {
                        startX = t[i].toInt() * st.scale
                        startY = t[i + 1].toInt() * st.scale
                        i += 2
                        if (i < t.size) {
                            if (isExtended) {
                                subH = (t[i].toInt() and 0xFF) * st.scale
                                i++
                                subW = if (i < t.size) (t[i].toInt() and 0xFF) * st.scale else subH
                            } else {
                                subW = (t[i].toInt() and 0xFF) * st.scale
                                subH = subW
                            }
                        }
                    }
                }
            }
            else -> { // unifont：双字节子形号
                if (i + 1 >= t.size) return index
                num = ((t[i].toInt() and 0xFF) shl 8) or (t[i + 1].toInt() and 0xFF)
                i++
            }
        }
        if (num == 0) return i
        if (st.current.size > 2) st.polylines.add(st.current.toFloatArray())
        st.current = ArrayList()
        val sub = subshapeGlyph(num, subH, subW, depth + 1) ?: return i
        for (poly in sub.strokes) {
            val moved = FloatArray(poly.size)
            var k = 0
            while (k < poly.size) {
                moved[k] = poly[k] + startX
                moved[k + 1] = poly[k + 1] + startY
                k += 2
            }
            st.polylines.add(moved)
        }
        if (fontType == TYPE_BIGFONT) {
            if (num == 2) {
                val adv = sub.maxX - startX
                if (adv > st.cx) { st.cx = adv; st.hasAdvance = true }
            }
        } else {
            st.cx = sub.maxX
            st.cy = sub.maxY
            if (sub.advance > 0f) st.hasAdvance = true
        }
        if (st.penDown) { st.current.add(st.cx); st.current.add(st.cy) }
        return i
    }

    private fun subshapeGlyph(num: Int, targetH: Float, targetW: Float, depth: Int): ShxGlyph? {
        val raw = data[num] ?: return null
        val bytecode = if (isBigFont && num > 255) stripBigFontPrefix(num, raw) else raw
        val cached = subshapeCache[num]
        val native = cached ?: parseShape(bytecode, initialPenDown = !isBigFont, flushEnd = false, depth = depth)
            .also { subshapeCache[num] = it }
        return if (fontType == TYPE_BIGFONT) {
            val g = if (native.height > 0f) {
                val norm = native.translated(-native.minX, -native.minY)
                val sx = if (norm.width > 0f) targetW / norm.width else 1f
                val sy = if (norm.height > 0f) targetH / norm.height else 1f
                ShxGlyph(
                    norm.strokes.map { p -> FloatArray(p.size) { k -> if (k % 2 == 0) p[k] * sx else p[k] * sy } },
                    norm.advance * sx,
                    norm.minX * sx, norm.minY * sy, norm.maxX * sx, norm.maxY * sy,
                )
            } else native
            g
        } else {
            val f = if (baseUp > 0) targetH / baseUp else 1f
            native.scaled(f)
        }
    }

    /** 命令 14 后跳过的命令长度。 */
    private fun skipCode(t: ByteArray, e0: Int): Int {
        if (e0 >= t.size) return e0
        var e = e0
        when (t[e].toInt() and 0xFF) {
            0, 1, 2, 5, 6 -> {}
            3, 4 -> e += 1
            8, 10 -> e += 2
            7 -> {
                when (fontType) {
                    TYPE_SHAPES -> e += 1
                    TYPE_BIGFONT -> {
                        e++
                        if (e < t.size) {
                            when (t[e].toInt() and 0xFF) {
                                0x8E -> Unit
                                0x8F -> if (verticalDualMode) e++
                                0 -> e += if (isExtended) 6 else 5
                            }
                        }
                    }
                    else -> e += 2
                }
            }
            9 -> {
                e++
                while (e < t.size) {
                    val a = t[e].toInt() and 0xFF
                    e++
                    if (e >= t.size) break
                    val b = t[e].toInt() and 0xFF
                    if (a == 0 && b == 0) break
                    e++
                }
            }
            11 -> e += 5
            12 -> e += 3
            13 -> {
                e++
                while (e < t.size) {
                    val a = t[e].toInt() and 0xFF
                    e++
                    if (e >= t.size) break
                    val b = t[e].toInt() and 0xFF
                    if ((a == 0 && b == 0) || e + 1 >= t.size) break
                    e++
                }
            }
        }
        return e
    }

    private fun octantArc(t: ByteArray, index: Int, st: State): Int {
        val i = index + 1
        if (i + 1 >= t.size) return index
        val radius = (t[i].toInt() and 0xFF) * st.scale
        val o = t[i + 1].toInt()
        val startOct = (o and 112) shr 4
        val count = o and 7
        val clockwise = o < 0
        val startAngle = QUARTER * startOct
        val span = (if (count == 0) 8 else count) * QUARTER
        val endAngle = if (clockwise) startAngle - span else startAngle + span
        val cx = st.cx - cos(startAngle) * radius
        val cy = st.cy - sin(startAngle) * radius
        val pts = tessellate(cx, cy, radius, startAngle, endAngle, clockwise)
        if (st.penDown && st.current.size >= 2) {
            st.current.removeAt(st.current.size - 1)
            st.current.removeAt(st.current.size - 1)
            for (p in pts) { st.current.add(p[0]); st.current.add(p[1]) }
        }
        val last = pts.last()
        st.cx = last[0]; st.cy = last[1]
        return i + 1
    }

    private fun fractionalArc(t: ByteArray, index: Int, st: State): Int {
        val i = index + 1
        if (i + 4 >= t.size) return index
        val s = t[i].toInt() and 0xFF
        val o = t[i + 1].toInt() and 0xFF
        val r1 = t[i + 2].toInt() and 0xFF
        val r2 = t[i + 3].toInt() and 0xFF
        val radius = (r1 * 255 + r2) * st.scale
        val l = t[i + 4].toInt()
        var u = (l and 112) shr 4
        var p = l and 7
        if (p == 0) p = 8
        if (o != 0) p--
        var endBase = QUARTER * p
        var step = ARC_STEP
        var m = 1
        if (l < 0) { step = -step; endBase = -endBase; m = -1 }
        var startAngle = QUARTER * u
        var endAngle = startAngle + endBase
        startAngle += QUARTER * s / 256 * m
        endAngle += QUARTER * o / 256 * m
        val cx = st.cx - radius * cos(startAngle)
        val cy = st.cy - radius * sin(startAngle)
        val nx = cx + radius * cos(endAngle)
        val ny = cy + radius * sin(endAngle)
        if (st.penDown) {
            val pts = sampleArc(cx, cy, radius, startAngle, endAngle, step)
            for (pt in pts) { st.current.add(pt[0]); st.current.add(pt[1]) }
        }
        st.cx = nx; st.cy = ny
        return i + 4
    }

    private fun bulgeArc(t: ByteArray, index: Int, st: State, multiple: Boolean): Int {
        var i = index
        while (i + 2 < t.size) {
            val dx = t[i + 1].toInt() * st.scale
            val dy = t[i + 2].toInt() * st.scale
            if (dx == 0f && dy == 0f) break
            if (i + 3 >= t.size) break
            val bulge = t[i + 3].toInt()
            val pts = arcFromBulge(st.cx, st.cy, dx, dy, (bulge / 127f).coerceIn(-1f, 1f))
            if (st.penDown) {
                for (k in 1 until pts.size) { st.current.add(pts[k][0]); st.current.add(pts[k][1]) }
            }
            st.cx += dx; st.cy += dy
            if (!multiple) return i + 3
            i += 3
        }
        return i
    }

    private fun arcFromBulge(x0: Float, y0: Float, dx: Float, dy: Float, bulge: Float): List<FloatArray> {
        val ex = x0 + dx; val ey = y0 + dy
        val chord = kotlin.math.hypot(dx, dy)
        if (abs(bulge) * chord / 2f == 0f) return listOf(floatArrayOf(x0, y0), floatArrayOf(ex, ey))
        val sweep = 4f * atan(abs(bulge))
        val radius = chord / (2f * sin(sweep / 2f))
        val midX = x0 + dx / 2f; val midY = y0 + dy / 2f
        var px = -dy / chord; var py = dx / chord
        val dist = abs(radius * cos(sweep / 2f))
        if (bulge < 0f) { px = -px; py = -py }
        val cx = midX + px * dist; val cy = midY + py * dist
        val startAngle = atan2(y0 - cy, x0 - cx)
        val endAngle = atan2(ey - cy, ex - cx)
        return tessellate(cx, cy, radius, startAngle, endAngle, bulge < 0f)
    }

    private fun tessellate(cx: Float, cy: Float, radius: Float, a0: Float, a1: Float, clockwise: Boolean): List<FloatArray> {
        val span = abs(a1 - a0)
        val n = max(1, floor(span / ARC_STEP).toInt())
        val out = ArrayList<FloatArray>(n + 1)
        out.add(floatArrayOf(cx + radius * cos(a0), cy + radius * sin(a0)))
        for (s in 1 until n) {
            val angle = if (clockwise) a0 - s.toFloat() / n * span else a0 + s.toFloat() / n * span
            out.add(floatArrayOf(cx + radius * cos(angle), cy + radius * sin(angle)))
        }
        out.add(floatArrayOf(cx + radius * cos(a1), cy + radius * sin(a1)))
        return out
    }

    private fun sampleArc(cx: Float, cy: Float, radius: Float, a0: Float, a1: Float, step: Float): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        var a = a0
        out.add(floatArrayOf(cx + radius * cos(a), cy + radius * sin(a)))
        if (step > 0f) {
            while (a + step < a1) {
                a += step
                out.add(floatArrayOf(cx + radius * cos(a), cy + radius * sin(a)))
            }
        } else {
            while (a + step > a1) {
                a += step
                out.add(floatArrayOf(cx + radius * cos(a), cy + radius * sin(a)))
            }
        }
        out.add(floatArrayOf(cx + radius * cos(a1), cy + radius * sin(a1)))
        return out
    }

    private class State {
        var cx = 0f
        var cy = 0f
        var scale = 1f
        var penDown = false
        var pendingAdvance = false
        var hasAdvance = false
        val polylines = ArrayList<FloatArray>()
        var current = ArrayList<Float>()
        val stack = ArrayList<FloatArray>()
    }

    companion object {
        private const val TYPE_SHAPES = "shapes"
        private const val TYPE_BIGFONT = "bigfont"
        private const val TYPE_UNIFONT = "unifont"
        private const val ORIENT_HORIZONTAL = "horizontal"
        private const val QUARTER = Math.PI.toFloat() / 4f
        private const val ARC_STEP = (Math.PI / 18.0).toFloat()
        private const val EPS = 1e-6f
        private const val MAX_DEPTH = 8

        /** 西文标定样本（大写字母/数字，测 cap 高）。 */
        private const val LATIN_PROBES = "ABEHKM58"
        /** 汉字标定样本（测墨迹高与步进）。 */
        private const val CJK_PROBES = "版权图号比例备注技术说明中线表"
        private const val CJK_PROBE_COUNT = 9
        /** 汉字墨迹高相对文字高度的目标比例（与 CAD 实测一致）。 */
        private const val CJK_INK = 0.90f

        /** GBK 编码（大字体以 GBK 双字节为字形码）；不支持时返回 null。 */
        private val GBK by lazy {
            runCatching { java.nio.charset.Charset.forName("GBK") }.getOrNull()
        }

        /** 字符 → GBK 双字节码（仅对可编码字符返回）。 */
        fun gbkCode(ch: Char): Int? {
            val cs = GBK ?: return null
            return try {
                val b = ch.toString().toByteArray(cs)
                if (b.size == 2) ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF) else null
            } catch (t: Throwable) {
                null
            }
        }

        /** 是否为汉字（含全角符号），决定走大字体与汉字缩放。 */
        fun isCjk(ch: Char): Boolean {
            val cp = ch.code
            return (cp in 0x2E80..0x9FFF) || (cp in 0xF900..0xFAFF) || (cp in 0xFF00..0xFFEF)
        }

        /** 解析 SHX 字节；失败返回 null（坏文件/非 SHX）。 */
        fun parse(bytes: ByteArray): ShxFont? {
            if (bytes.size < 8) return null
            var headerEnd = -1
            var i = 0
            while (i + 2 < bytes.size) {
                if ((bytes[i].toInt() and 0xFF) == 13 &&
                    (bytes[i + 1].toInt() and 0xFF) == 10 &&
                    (bytes[i + 2].toInt() and 0xFF) == 26
                ) { headerEnd = i + 3; break }
                i++
            }
            if (headerEnd < 0) return null
            val header = runCatching { String(bytes, 0, i, Charsets.US_ASCII) }.getOrNull()?.trim().orEmpty()
            val parts = header.split(" ")
            if (parts.size < 3) return null
            val fontType = parts[1].lowercase()
            if (fontType != TYPE_SHAPES && fontType != TYPE_BIGFONT && fontType != TYPE_UNIFONT) return null
            val cursor = Cursor(bytes, headerEnd)
            return try {
                when (fontType) {
                    TYPE_SHAPES -> parseShapes(cursor)
                    TYPE_BIGFONT -> parseBigFont(cursor)
                    else -> parseUnifont(cursor)
                }
            } catch (t: Throwable) {
                null
            }
        }

        private fun parseShapes(c: Cursor): ShxFont {
            c.skip(4) // 起始/结束形号
            val count = c.u16()
            if (count <= 0 || count > 65535) throw IllegalArgumentException("bad shape count")
            val recs = ArrayList<IntArray>(count)
            for (k in 0 until count) {
                val code = c.u16()
                val len = c.u16()
                if (len > 0) recs.add(intArrayOf(code, len))
            }
            val raw = HashMap<Int, ByteArray>(recs.size * 2)
            for (r in recs) {
                val b = c.read(r[1]) ?: break
                raw[r[0]] = b
            }
            var info = ""
            var baseUp = 8
            var baseDown = 2
            var height = 10
            var width = 10
            var orientation = ORIENT_HORIZONTAL
            var dualOrientation = false
            raw[0]?.let { block ->
                var l = -1
                for (k in block.indices) {
                    val v = block[k].toInt() and 0xFF
                    if (v == 13 || v == 10 || v == 0) { l = k; break }
                }
                if (l >= 0) {
                    info = runCatching { String(block, 0, l, Charsets.US_ASCII) }.getOrDefault("")
                    if (l + 3 < block.size) {
                        baseUp = block[l + 1].toInt() and 0xFF
                        baseDown = block[l + 2].toInt() and 0xFF
                        height = baseUp + baseDown
                        width = height
                        val o = block[l + 3].toInt() and 0xFF
                        orientation = if (o == 0 || o == 2) ORIENT_HORIZONTAL else "vertical"
                        dualOrientation = o == 2
                    }
                }
            }
            val data = HashMap<Int, ByteArray>(raw.size * 2)
            for ((code, b) in raw) {
                if (code == 0) { data[code] = b; continue }
                val z = b.indexOfFirst { (it.toInt() and 0xFF) == 0 }
                data[code] = if (z < 0) b else b.copyOfRange(z + 1, b.size)
            }
            return ShxFont(TYPE_SHAPES, info, baseUp, baseDown, height, width, data).apply {
                this.orientation = orientation
                this.dualOrientation = dualOrientation
            }
        }

        private fun parseBigFont(c: Cursor): ShxFont {
            c.skip(2)
            val count = c.i16()
            val tableLen = c.i16()
            if (count <= 0) throw IllegalArgumentException("bad char count")
            c.skip(tableLen * 4)
            // 先读完偏移表再取数据：条目彼此连续，字形数据在其后，不能边读条目边跳转。
            val recs = ArrayList<LongArray>(count)
            for (k in 0 until count) {
                val code = c.u16()
                val len = c.u16()
                val offset = c.u32()
                if (code == 0 && len == 0 && offset == 0L) continue
                recs.add(longArrayOf(code.toLong(), len.toLong(), offset))
            }
            val data = HashMap<Int, ByteArray>(recs.size * 2)
            for (r in recs) {
                val offset = r[2]
                if (offset < 0L || offset > Int.MAX_VALUE) continue
                c.position = offset.toInt()
                val b = c.read(r[1].toInt()) ?: continue
                data[r[0].toInt()] = b
            }
            var info = ""
            var baseUp = 8
            var baseDown = 2
            var height = 10
            var width = 10
            var orientation = ORIENT_HORIZONTAL
            var extended = false
            var verticalDual = false
            data[0]?.let { block ->
                val z = block.indexOfFirst { (it.toInt() and 0xFF) == 0 }
                if (z >= 0) {
                    info = runCatching { String(block, 0, z, Charsets.UTF_8) }.getOrDefault("")
                    val m = bigFontMetrics(block, z + 1)
                    if (m != null) {
                        baseUp = m[0]; baseDown = m[1]; height = m[2]; width = m[3]
                        orientation = if (m[4] == 0) ORIENT_HORIZONTAL else "vertical"
                        extended = m[5] != 0
                        verticalDual = m[6] != 0
                    }
                }
            }
            return ShxFont(TYPE_BIGFONT, info, baseUp, baseDown, height, width, data).apply {
                this.orientation = orientation
                this.isExtended = extended
                this.verticalDualMode = verticalDual
            }
        }

        private fun bigFontMetrics(b: ByteArray, start: Int): IntArray? {
            var n = start
            while (n < b.size && (b[n].toInt() and 0xFF) == 0) n++
            val remaining = b.size - n
            if (remaining <= 0) return null
            if (remaining >= 5) {
                val baseUp = b[n].toInt() and 0xFF
                val o = b[n + 2].toInt() and 0xFF
                val w = b[n + 3].toInt() and 0xFF
                return intArrayOf(baseUp, 0, baseUp, w, o, 1, 0)
            }
            if (remaining == 4 && (b[n + 1].toInt() and 0xFF) == 0 &&
                (b[n + 3].toInt() and 0xFF) > 0 && (b[n + 3].toInt() and 0xFF) != (b[n].toInt() and 0xFF)
            ) {
                val baseUp = b[n].toInt() and 0xFF
                val o = b[n + 2].toInt() and 0xFF
                val w = b[n + 3].toInt() and 0xFF
                return intArrayOf(baseUp, 0, baseUp, w, o, 1, 0)
            }
            if (remaining == 4) {
                val baseUp = b[n].toInt() and 0xFF
                val baseDown = b[n + 1].toInt() and 0xFF
                val o = b[n + 2].toInt() and 0xFF
                return intArrayOf(baseUp, baseDown, baseUp + baseDown, baseUp + baseDown, o, 0, 0)
            }
            if (remaining == 3) {
                val baseUp = b[n].toInt() and 0xFF
                val r = b[n + 1].toInt() and 0xFF
                return intArrayOf(baseUp, 0, baseUp, baseUp, r, 0, if (r == 2) 1 else 0)
            }
            return null
        }

        private fun parseUnifont(c: Cursor): ShxFont {
            val count = c.i32()
            if (count <= 0 || count > 1_000_000) throw IllegalArgumentException("bad unifont count")
            val infoLen = c.i16()
            val infoBlock = c.read(infoLen) ?: ByteArray(0)
            var info = ""
            var baseUp = 8
            var baseDown = 2
            var height = 10
            var width = 10
            var orientation = ORIENT_HORIZONTAL
            var dualOrientation = false
            if (infoBlock.isNotEmpty()) {
                val z = infoBlock.indexOfFirst { (it.toInt() and 0xFF) == 0 }
                if (z >= 0) {
                    info = runCatching { String(infoBlock, 0, z, Charsets.US_ASCII) }.getOrDefault("")
                    if (z + 3 < infoBlock.size) {
                        baseUp = infoBlock[z + 1].toInt() and 0xFF
                        baseDown = infoBlock[z + 2].toInt() and 0xFF
                        height = baseUp + baseDown
                        width = height
                        val o = infoBlock[z + 3].toInt() and 0xFF
                        orientation = if (o == 0 || o == 2) ORIENT_HORIZONTAL else "vertical"
                        dualOrientation = o == 2
                    }
                }
            }
            val data = HashMap<Int, ByteArray>(count * 2)
            for (k in 0 until count - 1) {
                val code = c.u16()
                val len = c.u16()
                if (len <= 0) continue
                val b = c.read(len) ?: break
                val z = b.indexOfFirst { (it.toInt() and 0xFF) == 0 }
                val bytecode = if (z < 0) b else b.copyOfRange(z + 1, b.size)
                if (bytecode.isNotEmpty()) data[code] = bytecode
            }
            return ShxFont(TYPE_UNIFONT, info, baseUp, baseDown, height, width, data).apply {
                this.orientation = orientation
                this.dualOrientation = dualOrientation
            }
        }

        private class Cursor(private val bytes: ByteArray, var position: Int) {
            fun skip(n: Int) { position += n }
            fun u16(): Int {
                if (position + 2 > bytes.size) throw IndexOutOfBoundsException()
                val v = ((bytes[position].toInt() and 0xFF) shl 8) or (bytes[position + 1].toInt() and 0xFF)
                position += 2
                return v
            }

            fun i16(): Int {
                if (position + 2 > bytes.size) throw IndexOutOfBoundsException()
                val v = ((bytes[position].toInt() and 0xFF) shl 8) or (bytes[position + 1].toInt() and 0xFF)
                position += 2
                return if (v >= 0x8000) v - 0x10000 else v
            }

            fun u32(): Long {
                if (position + 4 > bytes.size) throw IndexOutOfBoundsException()
                var v = 0L
                for (k in 0 until 4) v = (v shl 8) or (bytes[position + k].toInt() and 0xFF).toLong()
                position += 4
                return v
            }

            fun i32(): Int = u32().toInt()

            fun read(len: Int): ByteArray? {
                if (len < 0 || position + len > bytes.size) return null
                val out = bytes.copyOfRange(position, position + len)
                position += len
                return out
            }
        }
    }

    // 由解析阶段写入的可变元数据
    private var orientation = ORIENT_HORIZONTAL
    private var dualOrientation = false
    private var isExtended = false
    private var verticalDualMode = false
}

/** 一段文字的 SHX 笔画与总步进（图纸单位）。 */
class ShxRun(val glyphs: List<ShxGlyph>, val advance: Float)

/** 方向码 → 单位矢量（SHX 16 方向）。 */
private fun direction(dir: Int): FloatArray = when (dir) {
    0 -> floatArrayOf(1f, 0f)
    1 -> floatArrayOf(1f, 0.5f)
    2 -> floatArrayOf(1f, 1f)
    3 -> floatArrayOf(0.5f, 1f)
    4 -> floatArrayOf(0f, 1f)
    5 -> floatArrayOf(-0.5f, 1f)
    6 -> floatArrayOf(-1f, 1f)
    7 -> floatArrayOf(-1f, 0.5f)
    8 -> floatArrayOf(-1f, 0f)
    9 -> floatArrayOf(-1f, -0.5f)
    10 -> floatArrayOf(-1f, -1f)
    11 -> floatArrayOf(-0.5f, -1f)
    12 -> floatArrayOf(0f, -1f)
    13 -> floatArrayOf(0.5f, -1f)
    14 -> floatArrayOf(1f, -1f)
    else -> floatArrayOf(1f, -0.5f)
}

package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.ParseStats
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * G-code（CNC 加工路径）解析器。
 *
 * 逐行解析 RS-274/NGC 风格的 G-code，把加工轨迹离散为几何实体，
 * 复用了 DXF 侧的 [GeometryBuilder] 与紧凑几何模型，产出与其它解析器一致的 [DrawingModel]。
 *
 * 支持能力：
 * - 词法：字母 + 数值（如 `G1 X10.5 Y-3.2 F1000`），大小写不敏感；
 *   `N` 行号、`O` 程序号、`S/T/F/M` 等辅助字安全忽略。
 * - 注释：`;` 行注释与 `(...)` 块注释（可跨行）。
 * - 模态：G90/G91（绝对/增量）、G20/G21（英寸/毫米）、G17/G18/G19（平面）。
 * - 运动：G0 快速定位（细线）、G1 直线、G2 顺时针圆弧、G3 逆时针圆弧。
 * - 圆弧：IJK（圆心相对起点）与 R（半径）两种给定方式，离散为 ≤5° 一段的折线。
 *
 * 设计约束：离线、零第三方依赖；任何未知指令/非法数值都安全跳过，绝不抛异常。
 */
object GcodeParser {

    /** 词法单元：单个字母 + 可选空白 + 数值（支持 `10.`、`.5`、`1e3`）。 */
    private val WORD = Regex(
        "([A-Za-z])\\s*([-+]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?)",
    )

    private const val TWO_PI = (Math.PI * 2.0).toFloat()
    private const val DEG5 = (Math.PI / 36.0).toFloat() // 5° → 弧度
    private const val EPS = 1e-6f

    private const val LAYER_NAME = "0"
    private const val COLOR = 7
    private const val RAPID_WIDTH = 0.05f
    private const val FEED_WIDTH = 0.25f
    private const val INCH_TO_MM = 25.4f

    fun parse(bytes: ByteArray): DrawingModel {
        val startedAt = System.nanoTime()
        val text = String(bytes, Charsets.ISO_8859_1)
        val lines = stripComments(text).split('\n')
        val builder = GeometryBuilder()
        val layer = builder.layerIndex(LAYER_NAME, COLOR, false)

        var absolute = true // G90 绝对 / G91 增量
        var inch = false    // G20 英寸 / G21 毫米
        var plane = 17      // G17/G18/G19
        var motionMode = -1 // 运动方式模态：G0/G1/G2/G3 跨程序段保持
        var curX = 0f
        var curY = 0f

        for (raw in lines) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue

            val words = HashMap<Char, Float>()
            val gCodes = ArrayList<Int>()
            for (m in WORD.findAll(line)) {
                val letter = m.groupValues[1][0].uppercaseChar()
                val value = m.groupValues[2].toFloatOrNull()?.takeIf { it.isFinite() } ?: continue
                if (letter == 'G') {
                    val code = value.toInt()
                    // 只保留整数 G 码；形如 G1.0 的写法取整后仍可用。
                    if (abs(value - code) < 0.001f) gCodes.add(code)
                } else {
                    words[letter] = value
                }
            }
            // 运动码、坐标与圆心/半径都是模态的：没有 G 码的纯坐标段（`X20 Y10`）必须继续处理，
            // 只有既无 G 码、也无坐标/圆心字的程序段（F/S/M 等）才跳过。
            if (gCodes.isEmpty() && words.keys.none { it in "XYIJR" }) continue

            // 模态状态：同一程序段内可携带多个 G 码（如 `G21 G90 G0 X0 Y0`）。
            var lineMotion = -1
            for (code in gCodes) {
                when (code) {
                    90 -> absolute = true
                    91 -> absolute = false
                    20 -> inch = true
                    21 -> inch = false
                    17, 18, 19 -> plane = code
                    0, 1, 2, 3 -> if (lineMotion < 0) lineMotion = code
                    else -> { /* 其它 G 码（G4/G10/G28/G43 等）安全忽略 */ }
                }
            }
            // 运动 G 码是模态的：本段未指定时沿用上一段的运动方式
            if (lineMotion >= 0) motionMode = lineMotion
            if (motionMode < 0) continue
            val motion = motionMode
            // 仅处理 G17（XY）平面；非 G17 平面跳过该运动。
            if (plane != 17) continue

            val unit = if (inch) INCH_TO_MM else 1f
            // 目标坐标：缺省轴保持上一值；G91 时相对上一位置累加。
            val targetX = if (words.containsKey('X')) {
                (if (absolute) 0f else curX) + words.getValue('X') * unit
            } else {
                curX
            }
            val targetY = if (words.containsKey('Y')) {
                (if (absolute) 0f else curY) + words.getValue('Y') * unit
            } else {
                curY
            }

            when (motion) {
                0, 1 -> {
                    if (hypot(targetX - curX, targetY - curY) > EPS) {
                        builder.addGeometry(
                            EntityType.LINE,
                            layer,
                            COLOR,
                            if (motion == 0) RAPID_WIDTH else FEED_WIDTH,
                            floatArrayOf(curX, curY, targetX, targetY),
                        )
                    }
                    curX = targetX
                    curY = targetY
                }

                2, 3 -> {
                    val sampled = sampleArc(
                        curX, curY, targetX, targetY,
                        words, unit, clockwise = motion == 2,
                    )
                    if (sampled != null && sampled.size >= 4) {
                        builder.addGeometry(
                            EntityType.LWPOLYLINE, layer, COLOR, FEED_WIDTH, sampled,
                        )
                    }
                    curX = targetX
                    curY = targetY
                }
            }
        }

        val durationMs = (System.nanoTime() - startedAt) / 1_000_000
        val tmp = builder.buildWithSkipped(emptyMap(), durationMs, 0)
        return DrawingModel(
            geometry = tmp.geometry,
            layers = tmp.layers,
            blocks = tmp.blocks,
            inserts = tmp.inserts,
            bounds = tmp.bounds,
            extBounds = null,
            skippedCount = 0,
            stats = ParseStats("NC", durationMs, 0),
        )
    }

    /**
     * 把一段圆弧离散为折线点列（含起点与终点）。
     * 支持 IJK（圆心相对起点）与 R（半径）两种给定方式；两者都没有时返回 null。
     */
    private fun sampleArc(
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        words: Map<Char, Float>,
        unit: Float,
        clockwise: Boolean,
    ): FloatArray? {
        val i = words['I']
        val j = words['J']
        val rWord = words['R']

        val cx: Float
        val cy: Float
        val radius: Float
        val fullCircle: Boolean

        if (i != null && j != null) {
            // IJK：圆心 = 起点 + (I, J)，始终为增量，与 G90/G91 无关。
            cx = sx + i * unit
            cy = sy + j * unit
            radius = hypot(sx - cx, sy - cy)
            if (radius < EPS) return null
            fullCircle = abs(ex - sx) < EPS && abs(ey - sy) < EPS
        } else if (rWord != null) {
            // R：由起点、终点、半径反解圆心，按顺/逆时针方向选取合理解（劣弧）。
            val r = abs(rWord) * unit
            val dx = ex - sx
            val dy = ey - sy
            val chord = hypot(dx, dy)
            if (chord < EPS || chord > 2f * r + EPS) return null
            val midX = (sx + ex) / 2f
            val midY = (sy + ey) / 2f
            val h2 = r * r - (chord / 2f) * (chord / 2f)
            val h = sqrt(if (h2 < 0f) 0f else h2)
            val perpX = -dy / chord
            val perpY = dx / chord
            val c1X = midX + h * perpX
            val c1Y = midY + h * perpY
            // 叉积符号判定方向：>0 表示从起点到终点为逆时针。
            val cross1 = (sx - c1X) * (ey - c1Y) - (sy - c1Y) * (ex - c1X)
            if (clockwise) {
                cx = if (cross1 < 0f) c1X else midX - h * perpX
                cy = if (cross1 < 0f) c1Y else midY - h * perpY
            } else {
                cx = if (cross1 > 0f) c1X else midX - h * perpX
                cy = if (cross1 > 0f) c1Y else midY - h * perpY
            }
            radius = r
            fullCircle = false
        } else {
            return null
        }

        val startAngle = atan2(sy - cy, sx - cx)
        val endAngle = atan2(ey - cy, ex - cx)
        val delta = sweepAngle(startAngle, endAngle, clockwise, fullCircle)
        if (abs(delta) < EPS) return null
        return buildPolyline(cx, cy, radius, startAngle, delta)
    }

    /** 计算从 [startAngle] 到 [endAngle] 的有向转角：顺时针为负、逆时针为正。 */
    private fun sweepAngle(startAngle: Float, endAngle: Float, clockwise: Boolean, fullCircle: Boolean): Float {
        if (fullCircle) return if (clockwise) -TWO_PI else TWO_PI
        var d = (endAngle - startAngle) % TWO_PI
        if (clockwise) {
            if (d > 0f) d -= TWO_PI
        } else {
            if (d < 0f) d += TWO_PI
        }
        return d
    }

    /** 按有向转角离散为折线点列，每段不超过 5°。 */
    private fun buildPolyline(
        cx: Float,
        cy: Float,
        radius: Float,
        startAngle: Float,
        delta: Float,
    ): FloatArray {
        val steps = maxOf(1, ceil(abs(delta) / DEG5).toInt())
        val pts = FloatArray((steps + 1) * 2)
        var k = 0
        for (s in 0..steps) {
            val a = startAngle + delta * (s.toFloat() / steps)
            pts[k++] = cx + radius * cos(a)
            pts[k++] = cy + radius * sin(a)
        }
        return pts
    }

    /** 去除 `;` 行注释与 `(...)` 块注释；保留换行以维持程序段结构。 */
    private fun stripComments(text: String): String {
        val sb = StringBuilder(text.length)
        var inBlock = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inBlock) {
                if (c == ')') inBlock = false
                else if (c == '\n') sb.append('\n')
                i++
                continue
            }
            when (c) {
                '(' -> {
                    inBlock = true
                    i++
                }

                ';' -> {
                    while (i < text.length && text[i] != '\n') i++
                }

                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }
}

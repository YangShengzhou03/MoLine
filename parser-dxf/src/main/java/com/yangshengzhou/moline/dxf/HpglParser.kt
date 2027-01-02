package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.BlockDefinition
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.ParseStats
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * HPGL/PLT 绘图仪矢量格式解析器。
 *
 * 指令流以 `;` 分隔（可含换行），坐标对以逗号分隔、可带正负号。
 * 支持指令：IN/IP/SC/IW/LT（忽略）、PU/PD（抬笔/落笔）、PA/PR（绝对/相对坐标）、
 * AA/AR（绝对/相对圆弧）、CI（圆）、LB（文字，尽力解析）；其余未知指令安全跳过。
 *
 * 单位：1 HPGL 单位 = 0.025mm；Y 轴向上，与 CAD 一致，不做翻转。
 * 圆弧按每 ≤5° 离散为折线（LWPOLYLINE），圆采样为 CIRCLE。
 * 任何非法输入都安全跳过，绝不向调用方抛异常。
 */
object HpglParser {
    /** 1 HPGL 单位对应的毫米数。 */
    private const val UNIT_MM = 0.025f

    /** 圆弧离散的最大步距（度）。 */
    private const val ARC_STEP_DEG = 5.0

    /** 圆周率。 */
    private const val TWO_PI = 2.0 * Math.PI

    /** HPGL 标签默认终止符 ETX（ASCII 3）。 */
    private const val ETX: Char = 3.toChar()

    /** 单条圆弧离散的最大段数，防止异常大扫角导致超大数组分配。 */
    private const val MAX_ARC_SEGMENTS = 4096

    fun parse(bytes: ByteArray): DrawingModel {
        val startedAt = System.nanoTime()
        val builder = GeometryBuilder()
        // 全部 HPGL 实体归入默认 0 层，颜色 7（近黑）
        val layer = builder.layerIndex("0", 7, false)
        if (bytes.isNotEmpty()) {
            try {
                parseStream(String(bytes, Charsets.ISO_8859_1), builder, layer)
            } catch (_: Throwable) {
                // 解析过程任何异常（含 Error）都降级为“已解析的部分”，不抛给调用方
            }
        }
        return finish(builder, (System.nanoTime() - startedAt) / 1_000_000)
    }

    /** 冻结几何并套用 PLT 统计信息（GeometryBuilder 内部固定写 DXF 格式，这里重建为 PLT）。 */
    private fun finish(builder: GeometryBuilder, durationMs: Long): DrawingModel {
        val built = builder.buildWithSkipped(emptyMap<String, BlockDefinition>(), durationMs, 0)
        return DrawingModel(
            geometry = built.geometry,
            layers = built.layers,
            blocks = built.blocks,
            inserts = built.inserts,
            bounds = built.bounds,
            extBounds = built.extBounds,
            skippedCount = 0,
            stats = ParseStats("PLT", durationMs, 0),
            linetypes = built.linetypes,
        )
    }

    private fun parseStream(text: String, b: GeometryBuilder, layer: Int) {
        // 当前点（HPGL 原始单位）；坐标模式：false=绝对(PA)，true=相对(PR)
        var curX = 0f
        var curY = 0f
        var penDown = false
        var relative = false

        fun addLine(x1: Float, y1: Float, x2: Float, y2: Float) {
            if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) return
            if (x1 == x2 && y1 == y2) return
            b.addGeometry(EntityType.LINE, layer, 7, 0f, floatArrayOf(x1, y1, x2, y2))
        }

        // 按当前坐标模式移动画笔；draw=true 时相邻点连成线段
        fun moveOrDraw(pairs: FloatArray, draw: Boolean) {
            var i = 0
            while (i + 1 < pairs.size) {
                val rx = pairs[i]
                val ry = pairs[i + 1]
                val nx = if (relative) curX + rx else rx
                val ny = if (relative) curY + ry else ry
                val mmX = nx * UNIT_MM
                val mmY = ny * UNIT_MM
                if (draw) addLine(curX * UNIT_MM, curY * UNIT_MM, mmX, mmY)
                curX = nx
                curY = ny
                i += 2
            }
        }

        // AA/AR：圆心 + 扫角（度）。正扫角为顺时针，故数学角递减。
        fun handleArc(rest: String, centerRelative: Boolean) {
            val parts = rest.split(',')
            if (parts.size < 3) return
            val cxr = parts[0].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return
            val cyr = parts[1].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return
            val sweepDeg = parts[2].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return
            val cxRaw = if (centerRelative) curX + cxr else cxr
            val cyRaw = if (centerRelative) curY + cyr else cyr
            val cx = cxRaw * UNIT_MM
            val cy = cyRaw * UNIT_MM
            val sx = curX * UNIT_MM
            val sy = curY * UNIT_MM
            val dx = sx - cx
            val dy = sy - cy
            val r = sqrt(dx * dx + dy * dy)
            if (r <= 0f || !r.isFinite()) return
            val start = atan2(dy.toDouble(), dx.toDouble())
            // 扫角为 0 表示整圆；钳制到 [0, 4π]，防止异常大扫角导致离散点数爆炸
            val sweepRad = if (sweepDeg == 0f) TWO_PI
            else abs(Math.toRadians(sweepDeg.toDouble())).coerceIn(0.0, TWO_PI * 2.0)
            val end = start - sweepRad
            appendArc(b, layer, cx, cy, r, start, end)
        }

        // CI：半径（圆心为当前点）
        fun handleCircle(rest: String) {
            val rRaw = rest.split(',').firstOrNull()?.trim()?.toFloatOrNull() ?: return
            val r = rRaw * UNIT_MM
            if (r <= 0f || !r.isFinite()) return
            val cx = curX * UNIT_MM
            val cy = curY * UNIT_MM
            val n = 48
            val pts = FloatArray(n * 2)
            for (i in 0 until n) {
                val a = TWO_PI * i / n
                pts[i * 2] = (cx + r * cos(a)).toFloat()
                pts[i * 2 + 1] = (cy + r * sin(a)).toFloat()
            }
            b.addGeometry(EntityType.CIRCLE, layer, 7, 0f, pts)
        }

        // LB：标签文字，尽力解析为文字实体（解析困难时忽略，不报错）
        fun handleLabel(rest: String) {
            val content = rest.trim().trimEnd(ETX)
            if (content.isEmpty()) return
            b.addText(
                EntityType.TEXT, layer, 7, content,
                curX * UNIT_MM, curY * UNIT_MM,
                10f, 0f, 0, 1f,
            )
        }

        for (raw in text.split(';')) {
            val token = raw.trim()
            if (token.length < 2) continue
            // 指令为两个字母，其余为参数
            if (!token[0].isLetter() || !token[1].isLetter()) continue
            val cmd = token.substring(0, 2).uppercase()
            val rest = token.substring(2)
            when (cmd) {
                "IN" -> { /* 初始化，忽略 */ }
                "IP" -> { /* 原点设置，忽略 */ }
                "SC" -> { /* 缩放，忽略 */ }
                "IW" -> { /* 输入窗口，忽略 */ }
                "LT" -> { /* 线型，忽略 */ }
                "PU" -> {
                    penDown = false
                    moveOrDraw(parsePairs(rest), draw = false)
                }
                "PD" -> {
                    penDown = true
                    moveOrDraw(parsePairs(rest), draw = true)
                }
                "PA" -> {
                    relative = false
                    moveOrDraw(parsePairs(rest), draw = penDown)
                }
                "PR" -> {
                    relative = true
                    moveOrDraw(parsePairs(rest), draw = penDown)
                }
                "AA" -> handleArc(rest, centerRelative = false)
                "AR" -> handleArc(rest, centerRelative = true)
                "CI" -> handleCircle(rest)
                "LB" -> handleLabel(rest)
                else -> { /* 未知指令安全跳过 */ }
            }
        }
    }

    /** 把圆弧离散为折线实体（每段 ≤ ARC_STEP_DEG）。 */
    private fun appendArc(
        b: GeometryBuilder,
        layer: Int,
        cx: Float,
        cy: Float,
        r: Float,
        a0: Double,
        a1: Double,
    ) {
        val sweep = abs(a1 - a0)
        var n = ceil(sweep / Math.toRadians(ARC_STEP_DEG)).toInt().coerceIn(1, MAX_ARC_SEGMENTS)
        val pts = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val a = a0 + (a1 - a0) * i / n
            pts[i * 2] = (cx + r * cos(a)).toFloat()
            pts[i * 2 + 1] = (cy + r * sin(a)).toFloat()
        }
        b.addGeometry(EntityType.LWPOLYLINE, layer, 7, 0f, pts)
    }

    /** 解析逗号分隔的坐标对；任一坐标非法则跳过该对，保证成对对齐。 */
    private fun parsePairs(s: String): FloatArray {
        if (s.isBlank()) return FloatArray(0)
        val parts = s.split(',')
        val out = ArrayList<Float>(parts.size)
        var i = 0
        while (i + 1 < parts.size) {
            val x = parts[i].trim().toFloatOrNull()
            val y = parts[i + 1].trim().toFloatOrNull()
            if (x != null && y != null && x.isFinite() && y.isFinite()) {
                out.add(x)
                out.add(y)
            }
            i += 2
        }
        return out.toFloatArray()
    }
}

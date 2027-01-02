package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.ParseStats

/**
 * 点数据（CSV / XYZ / PTS / TXT）解析器。
 *
 * 逐行读取坐标对，把每个点渲染为填充小方块（SOLID），便于看图与测量点位的
 * 相对关系。常见变体都能兼容：
 * - 分隔符：逗号、分号、空格、制表符混用；
 * - 注释：`#`、`;`、`//` 开头的行整体跳过；
 * - 表头：首行不是数字（如 `X,Y,Z`）时自动跳过；
 * - 多余列（Z / 点号 / 属性）忽略，只取前两列；
 * - 科学计数与正负号照常解析。
 *
 * 方块半边长取图幅对角线的 0.4%，稀疏与密集数据都能清晰可见。
 * 任何非法输入都安全跳过，绝不向调用方抛异常。
 */
object PointsParser {

    /** 点标记半边长相对图幅对角线的比例。 */
    private const val MARK_RATIO = 0.004f

    fun parse(bytes: ByteArray): DrawingModel {
        val startedAt = System.nanoTime()
        val text = String(bytes, Charsets.ISO_8859_1)
        val xs = ArrayList<Float>(1024)
        val ys = ArrayList<Float>(1024)

        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#") || line.startsWith(";") || line.startsWith("//")) continue
            val tokens = line.split(',', ';', ' ', '\t')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (tokens.size < 2) continue
            val x = tokens[0].toFloatOrNull() ?: continue
            val y = tokens[1].toFloatOrNull() ?: continue
            if (!x.isFinite() || !y.isFinite()) continue
            xs.add(x)
            ys.add(y)
        }

        val builder = GeometryBuilder()
        val layer = builder.layerIndex("0", 7, false)
        if (xs.isNotEmpty()) {
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (i in xs.indices) {
                val x = xs[i]
                val y = ys[i]
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
            val diag = maxOf(maxX - minX, maxY - minY).coerceAtLeast(1e-6f)
            val h = diag * MARK_RATIO
            for (i in xs.indices) {
                val x = xs[i]
                val y = ys[i]
                // 顶点顺序 p1,p2,p4,p3,p1（与 DXF SOLID 一致），渲染层闭合并填充
                builder.addGeometry(
                    EntityType.SOLID, layer, 7, 0f,
                    floatArrayOf(
                        x - h, y - h,
                        x + h, y - h,
                        x + h, y + h,
                        x - h, y + h,
                        x - h, y - h,
                    ),
                )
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
            stats = ParseStats("PTS", durationMs, 0),
        )
    }
}

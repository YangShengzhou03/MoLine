package com.yangshengzhou.moline.core

import java.util.HashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 把 DrawingModel 中的 INSERT 记录展开成实际几何，供渲染使用。
 *
 * 递归展开块中嵌套的 INSERT（带访问栈环检测与深度/规模上限，超限计入 skipped）；
 * 展开后的实体继承 INSERT 的图层；颜色保留块内实体自身的 ACI 色，
 * BYBLOCK(0) 的实体继承 INSERT 的颜色。文字与 ATTRIB 旋度统一按弧度。
 */
object BlockExpander {
    /** 嵌套展开最大深度，防御异常深层嵌套。 */
    private const val MAX_DEPTH = 16
    /** MINSERT 单维阵列上限。 */
    private const val MAX_CELLS = 4096
    /** 单次 INSERT 展开的最大实体数，超出降级为单插入。 */
    private const val MAX_EXPANDED_ENTITIES = 1_500_000
    /** 整图展开的最大总实体数，超出后停止展开避免 OOM。 */
    private const val MAX_TOTAL_ENTITIES = 1_500_000
    /** 组码 256：随层取色，保留给渲染层解析。 */
    private const val BYLAYER = 256

    fun expand(model: DrawingModel): DrawingModel {
        if (model.inserts.isEmpty() && model.layouts.all { it.inserts.isEmpty() }) return model

        val ms = expandSpace(model.geometry, model.inserts, model.blocks, model.skippedCount)
        var layoutSkipped = 0
        val layouts = model.layouts.map { layout ->
            val res = expandSpace(layout.geometry, layout.inserts, model.blocks, 0)
            layoutSkipped += res.skipped
            val bounds = computeBounds(res.geometry.vertices).takeIf { !it.isEmpty } ?: layout.bounds
            // 保留 INSERT 记录：BOM 属性提取依赖它（渲染层不使用）
            LayoutPage(layout.name, res.geometry, layout.inserts, bounds)
        }

        val bounds = model.extBounds ?: computeBounds(ms.geometry.vertices)
        return DrawingModel(
            geometry = ms.geometry,
            layers = model.layers,
            blocks = model.blocks,
            // 保留原始 INSERT 记录供 BOM 属性提取使用；几何已展开，渲染层不读该字段
            inserts = model.inserts,
            bounds = bounds,
            extBounds = model.extBounds,
            skippedCount = ms.skipped + layoutSkipped,
            stats = model.stats,
            linetypes = model.linetypes,
            layouts = layouts,
        )
    }

    private class ExpandResult(val geometry: GeometryModel, val skipped: Int)

    /** 仿射变换 (x,y) -> (a*x + b*y + tx, c*x + d*y + ty)。 */
    private class Mat(
        val a: Float,
        val b: Float,
        val c: Float,
        val d: Float,
        val tx: Float,
        val ty: Float,
    ) {
        fun applyX(x: Float, y: Float): Float = a * x + b * y + tx
        fun applyY(x: Float, y: Float): Float = c * x + d * y + ty

        /** self ∘ other：先应用 other，再应用 self。 */
        fun times(other: Mat): Mat = Mat(
            a * other.a + b * other.c,
            a * other.b + b * other.d,
            c * other.a + d * other.c,
            c * other.b + d * other.d,
            a * other.tx + b * other.ty + tx,
            c * other.tx + d * other.ty + ty,
        )
    }

    private val UNIT = Mat(1f, 0f, 0f, 1f, 0f, 0f)

    /** INSERT 变换：块局部坐标 p -> R·S·(p - base) + insertPos。 */
    private fun insertMat(insert: InsertRecord, baseX: Float, baseY: Float): Mat {
        val rot = Math.toRadians(insert.rotation.toDouble())
        val c = cos(rot).toFloat()
        val s = sin(rot).toFloat()
        val a = c * insert.scaleX
        val b = -s * insert.scaleY
        val cc = s * insert.scaleX
        val d = c * insert.scaleY
        return Mat(
            a, b, cc, d,
            insert.x - (a * baseX + b * baseY),
            insert.y - (cc * baseX + d * baseY),
        )
    }

    /** 原始类型缓冲：装箱 ArrayList 在百万级实体下会吃掉数百 MB 堆，直接 OOM。 */
    private class FloatBuf(cap: Int) {
        var a = FloatArray(if (cap > 0) cap else 16)
        var n = 0
        fun add(v: Float) {
            if (n == a.size) {
                val bigger = FloatArray(a.size + (a.size shr 1) + 16)
                System.arraycopy(a, 0, bigger, 0, n)
                a = bigger
            }
            a[n++] = v
        }
        fun toArray(): FloatArray = if (n == a.size && n > 0) a else a.copyOf(n)
    }

    private class IntBuf(cap: Int) {
        var a = IntArray(if (cap > 0) cap else 16)
        var n = 0
        fun add(v: Int) {
            if (n == a.size) {
                val bigger = IntArray(a.size + (a.size shr 1) + 16)
                System.arraycopy(a, 0, bigger, 0, n)
                a = bigger
            }
            a[n++] = v
        }
        fun toArray(): IntArray = if (n == a.size && n > 0) a else a.copyOf(n)
    }

    /** 收集器：把展开结果写入紧凑布局，并统计产出/跳过数。 */
    private class Emitter(
        private val verts: FloatBuf,
        private val types: IntBuf,
        private val offsets: IntBuf,
        private val counts: IntBuf,
        private val layerIds: IntBuf,
        private val colors: IntBuf,
        private val widths: FloatBuf,
        private val lts: IntBuf,
        private val texts: ArrayList<TextEntity>,
        private val hatches: ArrayList<HatchLoops>,
    ) {
        var skipped = 0
        var emitted = 0

        /** 追加实体并返回其新序号（供 HATCH 侧表登记）。 */
        fun emit(
            type: Int,
            src: FloatArray,
            srcOffset: Int,
            n: Int,
            width: Float,
            color: Int,
            linetype: Int,
            m: Mat,
            layerIndex: Int,
        ): Int {
            types.add(type)
            offsets.add(verts.n)
            counts.add(n)
            layerIds.add(layerIndex)
            colors.add(color)
            widths.add(width)
            lts.add(linetype)
            var i = 0
            val nv = n * 2
            while (i < nv) {
                val x = src[srcOffset + i]
                val y = src[srcOffset + i + 1]
                verts.add(m.applyX(x, y))
                verts.add(m.applyY(x, y))
                i += 2
            }
            emitted++
            return types.n - 1
        }

        /** 展开 HATCH 填充环：每个环的顶点随 INSERT 变换到世界坐标。 */
        fun emitHatch(entityIndex: Int, h: HatchLoops, m: Mat) {
            val out = ArrayList<FloatArray>(h.loops.size)
            for (lp in h.loops) {
                val t = FloatArray(lp.size)
                var i = 0
                while (i + 1 < lp.size) {
                    t[i] = m.applyX(lp[i], lp[i + 1])
                    t[i + 1] = m.applyY(lp[i], lp[i + 1])
                    i += 2
                }
                out.add(t)
            }
            hatches.add(HatchLoops(entityIndex, out, h.solidFill, h.pattern?.let { transformPattern(it, m) }))
        }

        /** 图案随块变换：原点平移，角度/间距向量按线性部分旋转缩放。 */
        private fun transformPattern(p: HatchPattern, m: Mat): HatchPattern {
            val lines = ArrayList<HatchPatternLine>(p.lines.size)
            for (pl in p.lines) {
                val rad = Math.toRadians(pl.angle.toDouble())
                val dx = m.a * cos(rad).toFloat() + m.b * sin(rad).toFloat()
                val dy = m.c * cos(rad).toFloat() + m.d * sin(rad).toFloat()
                lines.add(
                    HatchPatternLine(
                        angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat(),
                        originX = m.applyX(pl.originX, pl.originY),
                        originY = m.applyY(pl.originX, pl.originY),
                        offsetX = m.a * pl.offsetX + m.b * pl.offsetY,
                        offsetY = m.c * pl.offsetX + m.d * pl.offsetY,
                        dashes = pl.dashes,
                    ),
                )
            }
            return HatchPattern(lines)
        }

        fun emitText(t: TextEntity, m: Mat, rotDeg: Float, scale: Float, layerIndex: Int, byBlockColor: Int) {
            texts.add(
                t.copy(
                    entityIndex = -1,
                    layerIndex = layerIndex,
                    insertX = m.applyX(t.insertX, t.insertY),
                    insertY = m.applyY(t.insertX, t.insertY),
                    height = t.height * scale,
                    rotation = t.rotation + Math.toRadians(rotDeg.toDouble()).toFloat(),
                    colorIndex = if (t.colorIndex == 0) byBlockColor else t.colorIndex,
                    fitWidth = t.fitWidth * scale,
                ),
            )
        }

        fun addAttrib(a: Attrib, m: Mat, rotDeg: Float, scale: Float, layerIndex: Int, color: Int) {
            texts.add(
                TextEntity(
                    entityIndex = -1,
                    layerIndex = layerIndex,
                    content = a.value,
                    insertX = m.applyX(a.x, a.y),
                    insertY = m.applyY(a.x, a.y),
                    height = (if (a.height > 0f) a.height else 2.5f) * scale,
                    rotation = Math.toRadians((a.rotation + rotDeg).toDouble()).toFloat(),
                    align = 0,
                    colorIndex = color,
                    widthFactor = 1f,
                    verticalAlign = 0,
                    fitWidth = 0f,
                    obliqueSkew = 0f,
                    fontHint = 0,
                ),
            )
        }
    }

    /**
     * 块内实体的有效图层：图层 0 是"随块"语义，取 INSERT 所在图层；
     * 其余图层保持自身（AutoCAD/HiCAD 同规则，否则家具/设备层整层被刷白）。
     */
    private fun effectiveLayer(ownLayer: Int, insertLayer: Int): Int = if (ownLayer == 0) insertLayer else ownLayer

    /**
     * 块内实体的有效颜色：只有 BYBLOCK(0) 继承 INSERT 颜色；
     * BYLAYER(256) 必须保留，交给渲染层按各自图层取色。
     */
    private fun effectiveColor(ownColor: Int, byBlockColor: Int): Int =
        if (ownColor == 0) byBlockColor else ownColor

    private fun emitInsert(
        emitter: Emitter,
        block: BlockDefinition,
        insert: InsertRecord,
        blocks: Map<String, BlockDefinition>,
        stack: MutableSet<String>,
        depth: Int,
        parent: Mat,
        parentRotDeg: Float,
        parentScale: Float,
        layerIndex: Int,
        insertColor: Int,
    ) {
        if (!stack.add(block.name)) {
            emitter.skipped++
            return
        }
        if (depth > MAX_DEPTH) {
            emitter.skipped++
            stack.remove(block.name)
            return
        }
        val bg = block.model
        val local = insertMat(insert, block.baseX, block.baseY)
        val m = parent.times(local)
        val rotDeg = parentRotDeg + insert.rotation
        val scale = parentScale * max(abs(insert.scaleX), abs(insert.scaleY))

        val insertMap = HashMap<Int, InsertRecord>()
        for (i in bg.inserts) insertMap[i.entityIndex] = i
        val textMap = HashMap<Int, MutableList<TextEntity>>()
        for (t in bg.textEntities) {
            textMap.getOrPut(t.entityIndex) { ArrayList(2) }.add(t)
        }
        val hatchMap = HashMap<Int, HatchLoops>()
        for (h in bg.hatchLoops) hatchMap[h.entityIndex] = h

        var rows = insert.rows.coerceIn(1, MAX_CELLS)
        var cols = insert.cols.coerceIn(1, MAX_CELLS)
        val cells = rows.toLong() * cols.toLong()
        if (cells * bg.entityCount > MAX_EXPANDED_ENTITIES) {
            emitter.skipped += (cells * bg.entityCount - bg.entityCount)
                .coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            rows = 1
            cols = 1
        }

        for (r in 0 until rows) {
            for (col in 0 until cols) {
                if (emitter.emitted >= MAX_TOTAL_ENTITIES) {
                    emitter.skipped += (rows - r) * cols * bg.entityCount
                    stack.remove(block.name)
                    return
                }
                val cellMat = m.times(Mat(1f, 0f, 0f, 1f, col * insert.colSpacing, r * insert.rowSpacing))
                for (e in 0 until bg.entityCount) {
                    val childLayer = effectiveLayer(bg.layerIds[e], layerIndex)
                    if (bg.entityTypes[e] == EntityType.INSERT.code) {
                        val child = insertMap[e]
                        if (child != null) {
                            val childBlock = blocks[child.blockName]
                            if (childBlock == null) {
                                emitter.skipped++
                            } else {
                                emitInsert(
                                    emitter, childBlock, child, blocks, stack, depth + 1,
                                    cellMat, rotDeg, scale, childLayer,
                                    effectiveColor(bg.colorIndices[e], insertColor),
                                )
                            }
                            continue
                        }
                    }
                    val off = bg.entityOffsets[e]
                    val n = bg.entityCounts[e]
                    val color = effectiveColor(bg.colorIndices[e], insertColor)
                    val newIndex = emitter.emit(
                        bg.entityTypes[e], bg.vertices, off, n, bg.lineWidths[e],
                        color, bg.linetypeOf(e), cellMat, childLayer,
                    )
                    hatchMap[e]?.let { emitter.emitHatch(newIndex, it, cellMat) }
                    textMap[e]?.let { list ->
                        for (t in list) {
                            emitter.emitText(
                                t, cellMat, rotDeg, scale,
                                effectiveLayer(t.layerIndex, childLayer), color,
                            )
                        }
                    }
                }
            }
        }

        // 块引用携带的 ATTRIB 属性文字：坐标为块局部坐标，随 INSERT 变换到世界坐标；
        // 不可见属性仅用于 BOM，不绘制。旋转为局部角 + INSERT 角（统一转弧度）。
        for (a in insert.attribs) {
            if (a.invisible || a.value.isEmpty()) continue
            emitter.addAttrib(a, m, rotDeg, scale, layerIndex, BYLAYER)
        }
        stack.remove(block.name)
    }

    private fun expandSpace(
        g: GeometryModel,
        inserts: List<InsertRecord>,
        blocks: Map<String, BlockDefinition>,
        skippedStart: Int,
    ): ExpandResult {
        val verts = FloatBuf(g.vertices.size)
        val types = IntBuf(g.entityTypes.size)
        val offsets = IntBuf(g.entityOffsets.size)
        val counts = IntBuf(g.entityCounts.size)
        val layerIds = IntBuf(g.layerIds.size)
        val colors = IntBuf(g.colorIndices.size)
        val widths = FloatBuf(g.lineWidths.size)
        val lts = IntBuf(if (g.linetypeIds.size == g.entityCount) g.entityCount else 0)
        val texts = ArrayList<TextEntity>(g.textEntities.size)
        val hatches = ArrayList<HatchLoops>()
        var skipped = skippedStart

        // 预建索引：INSERT 与文字按实体号 O(1) 命中，避免双重线性扫描。
        val insertMap = HashMap<Int, InsertRecord>(inserts.size)
        for (ins in inserts) insertMap[ins.entityIndex] = ins
        val textMap = HashMap<Int, MutableList<TextEntity>>()
        for (t in g.textEntities) {
            textMap.getOrPut(t.entityIndex) { ArrayList(2) }.add(t)
        }
        val hatchMap = HashMap<Int, HatchLoops>()
        for (h in g.hatchLoops) hatchMap[h.entityIndex] = h

        val emitter = Emitter(verts, types, offsets, counts, layerIds, colors, widths, lts, texts, hatches)
        val stack = HashSet<String>()
        for (e in 0 until g.entityCount) {
            if (emitter.emitted >= MAX_TOTAL_ENTITIES) {
                skipped += g.entityCount - e
                break
            }
            val insert = insertMap[e]
            if (insert == null) {
                val newIndex = emitter.emit(
                    g.entityTypes[e], g.vertices, g.entityOffsets[e], g.entityCounts[e],
                    g.lineWidths[e], g.colorIndices[e],
                    if (g.linetypeIds.size == g.entityCount) g.linetypeIds[e] else 0,
                    UNIT, g.layerIds[e],
                )
                hatchMap[e]?.let { emitter.emitHatch(newIndex, it, UNIT) }
                textMap[e]?.let { texts.addAll(it) }
                continue
            }
            val block = blocks[insert.blockName]
            if (block == null) {
                skipped++
                continue
            }
            val layerIndex = g.layerIds[e]
            val insertColor = g.colorIndices[e]
            stack.clear()
            val beforeEmitted = emitter.emitted
            val beforeSkipped = emitter.skipped
            emitInsert(emitter, block, insert, blocks, stack, 0, UNIT, 0f, 1f, layerIndex, insertColor)
            skipped += emitter.skipped - beforeSkipped
            if (emitter.emitted == beforeEmitted) skipped++
        }

        return ExpandResult(
            GeometryModel(
                vertices = verts.toArray(),
                entityTypes = types.toArray(),
                entityOffsets = offsets.toArray(),
                entityCounts = counts.toArray(),
                layerIds = layerIds.toArray(),
                colorIndices = colors.toArray(),
                lineWidths = widths.toArray(),
                textEntities = texts,
                linetypeIds = lts.toArray(),
                hatchLoops = hatches,
            ),
            skipped,
        )
    }

    private fun computeBounds(vertices: FloatArray): BoundingBox {
        if (vertices.isEmpty()) return BoundingBox(0f, 0f, 0f, 0f)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var seen = false
        var i = 0
        while (i + 1 < vertices.size) {
            val x = vertices[i]
            val y = vertices[i + 1]
            if (x.isFinite() && y.isFinite()) {
                seen = true
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            i += 2
        }
        return if (seen) BoundingBox(minX, minY, maxX, maxY) else BoundingBox(0f, 0f, 0f, 0f)
    }
}

package com.yangshengzhou.moline.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 图框识别与分页：模型空间里并排绘制多张图框时，按图框把图纸切分为多个 [LayoutPage]，
 * 查看器页签逐页显示。识别顺序对齐 HiCAD：
 * 块引用外框 → 闭合多段线矩形 → 四条线段 → 几何聚类。
 *
 * 页矩形取图框的实际绘制外廓（如 420×297），不做重新居中近似；
 * 页内容按实体包围盒与图框的实重叠筛选（文字用估算框）。
 */
object FrameSplitter {
    /** 页面相对图框外扩的毫米数，避免图框边线上的宽文字被切半。 */
    private const val CLIP_PAD = 2f

    /** 单张图纸最多切分页数，防御把大量同尺寸块误判成图框。 */
    private const val MAX_PAGES = 64

    /** 超过该实体数不再尝试散线聚类兜底（详图必为单张，且聚类代价是 O(n) 哈希建表）。 */
    private const val CLUSTER_LIMIT = 12000

    private val FRAME_NAME = Regex("图框|标题栏|frame|title\\s*block", RegexOption.IGNORE_CASE)

    /** ISO A 系列图纸尺寸（毫米）；模型空间图框按 1:1 插入。 */
    private val PAPER_SIZES = arrayOf(
        1189f to 841f, 841f to 594f, 594f to 420f,
        420f to 297f, 297f to 210f, 210f to 148f,
    )

    private class FrameBox(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val pageNo: Int = 0,
    ) {
        val width: Float get() = x2 - x1
        val height: Float get() = y2 - y1
    }

    /** 识别并切页；图框少于 2 个时返回空（模型空间本身即完整图纸）。 */
    fun split(model: DrawingModel): List<LayoutPage> {
        val frames = detectFrames(model)
        if (frames.size < 2) return emptyList()
        order(frames)
        val pages = frames.mapIndexed { i, f ->
            val name = if (f.pageNo > 0) "图纸 ${f.pageNo}" else "图纸 ${i + 1}"
            buildPage(model, f, name)
        }
        return pages
    }

    private fun detectFrames(model: DrawingModel): MutableList<FrameBox> {
        val frames = ArrayList<FrameBox>()
        // 1. 块引用外框
        for (ins in model.inserts) {
            val block = model.blocks[ins.blockName] ?: continue
            val box = transformedBlockBox(ins, block) ?: continue
            if (box.width < 150f || box.height < 100f) continue
            if (paperSizeFor(box.width, box.height) == null &&
                !FRAME_NAME.containsMatchIn(ins.blockName)
            ) continue
            if (frames.any { abs(it.x1 - box.minX) < 1f && abs(it.y1 - box.minY) < 1f }) continue
            var pageNo = 0
            for (a in ins.attribs) {
                if (a.tag == "第几页") a.value.trim().toIntOrNull()?.let { pageNo = it }
            }
            frames.add(FrameBox(box.minX, box.minY, box.maxX, box.maxY, pageNo))
        }
        // 2. 爆炸成闭合多段线矩形的图框
        for (b in framesFromGeometry(model.geometry)) addIfAbsent(frames, b)
        // 3. 进一步爆炸成四条线段的图框
        for (b in framesFromLines(model.geometry)) addIfAbsent(frames, b)
        // 4. 兜底：几何聚类（既非块也非多段线的散线图框）
        if (frames.size < 2) {
            for (b in framesFromClusters(model.geometry)) addIfAbsent(frames, b)
        }
        return plausible(frames)
    }

    /**
     * 图框可信度过滤：只保留等于常见图纸尺寸（±8%）且彼此不重叠的候选。
     * 家具、门窗、洁具等块也常是「纸张量级」的矩形，此前被误判成图框，
     * 既产生一堆假页签，又让分页按 页数×实体数 做重复筛选（大图纸上耗时数秒）。
     */
    private fun plausible(frames: MutableList<FrameBox>): MutableList<FrameBox> {
        val kept = ArrayList<FrameBox>(frames.size)
        outer@ for (f in frames) {
            val jitter = 0.08f
            val paper = paperSizeFor(f.width, f.height, jitter) ?: continue
            val dx = abs(f.width - paper.first)
            val dy = abs(f.height - paper.second)
            if (dx > paper.first * jitter || dy > paper.second * jitter) continue
            for (k in kept) {
                val ox = min(k.x2, f.x2) - max(k.x1, f.x1)
                val oy = min(k.y2, f.y2) - max(k.y1, f.y1)
                if (ox > 0f && oy > 0f) {
                    val inter = ox * oy
                    val union = f.width * f.height + k.width * k.height - inter
                    if (union > 0f && inter / union > 0.35f) continue@outer
                }
            }
            kept.add(f)
            if (kept.size >= MAX_PAGES) break
        }
        return kept
    }

    private fun addIfAbsent(frames: MutableList<FrameBox>, b: FrameBox) {
        if (frames.any { abs(it.x1 - b.x1) < 2f && abs(it.y1 - b.y1) < 2f }) return
        frames.add(b)
    }

    /** 识别结果按阅读顺序排序：先上下分行（行内左→右），再自上而下。 */
    private fun order(frames: MutableList<FrameBox>) {
        val heights = frames.map { it.y2 - it.y1 }.sorted()
        val typical = heights[heights.size / 2].coerceAtLeast(1f)
        val tol = typical * 0.5f
        class Row(var cy: Float, val items: MutableList<FrameBox>)
        val rows = ArrayList<Row>()
        for (f in frames.sortedByDescending { (it.y1 + it.y2) / 2f }) {
            val cy = (f.y1 + f.y2) / 2f
            val row = rows.firstOrNull { abs(it.cy - cy) <= tol }
            if (row != null) {
                row.items.add(f)
                var sum = 0f
                for (it in row.items) sum += (it.y1 + it.y2) / 2f
                row.cy = sum / row.items.size
            } else {
                rows.add(Row(cy, mutableListOf(f)))
            }
        }
        rows.sortByDescending { it.cy }
        frames.clear()
        for (r in rows) frames.addAll(r.items.sortedBy { it.x1 })
    }

    /** 块引用变换后的绘制外廓（仅用非文字、非嵌套 INSERT 的实体，文字宽度不可靠）。 */
    private fun transformedBlockBox(ins: InsertRecord, block: BlockDefinition): BoundingBox? {
        val g = block.model
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var seen = false
        for (i in 0 until g.entityCount) {
            val t = g.typeOf(i)
            if (t == EntityType.TEXT || t == EntityType.MTEXT || t == EntityType.INSERT) continue
            val b = g.boundsOf(i)
            if (b.isEmpty) continue
            seen = true
            if (b.minX < minX) minX = b.minX
            if (b.minY < minY) minY = b.minY
            if (b.maxX > maxX) maxX = b.maxX
            if (b.maxY > maxY) maxY = b.maxY
        }
        if (!seen) return null
        val rot = Math.toRadians(ins.rotation.toDouble())
        val c = cos(rot).toFloat()
        val s = sin(rot).toFloat()
        val a = c * ins.scaleX
        val b = -s * ins.scaleY
        val cc = s * ins.scaleX
        val d = c * ins.scaleY
        val tx = ins.x - (a * block.baseX + b * block.baseY)
        val ty = ins.y - (cc * block.baseX + d * block.baseY)
        val xs = floatArrayOf(minX, maxX, maxX, minX)
        val ys = floatArrayOf(minY, minY, maxY, maxY)
        var ox1 = Float.MAX_VALUE
        var oy1 = Float.MAX_VALUE
        var ox2 = -Float.MAX_VALUE
        var oy2 = -Float.MAX_VALUE
        for (i in 0 until 4) {
            val px = a * xs[i] + b * ys[i] + tx
            val py = cc * xs[i] + d * ys[i] + ty
            if (px < ox1) ox1 = px
            if (px > ox2) ox2 = px
            if (py < oy1) oy1 = py
            if (py > oy2) oy2 = py
        }
        return BoundingBox(ox1, oy1, ox2, oy2)
    }

    private fun paperSizeFor(w: Float, h: Float, tolerance: Float = 0.04f): Pair<Float, Float>? {
        var best: Pair<Float, Float>? = null
        var bestErr = Float.MAX_VALUE
        for ((a, b) in PAPER_SIZES) {
            for ((sw, sh) in arrayOf(a to b, b to a)) {
                val err = abs(w - sw) + abs(h - sh)
                if (err <= tolerance * (sw + sh) * 0.5f + 6f && err < bestErr) {
                    best = sw to sh
                    bestErr = err
                }
            }
        }
        return best
    }

    /** 闭合多段线矩形：4..8 个轴对齐角点，图纸比例，尺寸在图纸量级。 */
    private fun framesFromGeometry(g: GeometryModel): List<FrameBox> {
        val boxes = ArrayList<FrameBox>()
        for (i in 0 until g.entityCount) {
            val t = g.typeOf(i)
            if (t != EntityType.LWPOLYLINE && t != EntityType.POLYLINE) continue
            val n = g.entityCounts[i]
            if (n < 4 || n > 8) continue
            val off = g.entityOffsets[i]
            var x1 = Float.MAX_VALUE
            var y1 = Float.MAX_VALUE
            var x2 = -Float.MAX_VALUE
            var y2 = -Float.MAX_VALUE
            var k = 0
            while (k < n) {
                val x = g.vertices[off + k * 2]
                val y = g.vertices[off + k * 2 + 1]
                if (x < x1) x1 = x
                if (x > x2) x2 = x
                if (y < y1) y1 = y
                if (y > y2) y2 = y
                k++
            }
            val w = x2 - x1
            val h = y2 - y1
            if (w < 150f || h < 100f || w > 1600f || h > 1200f) continue
            val ratio = w / h
            if (!((ratio >= 1.15f && ratio <= 1.85f) || (ratio >= 0.54f && ratio <= 0.87f))) continue
            var axisAligned = true
            for (e in 0 until n) {
                val ax = g.vertices[off + e * 2]
                val ay = g.vertices[off + e * 2 + 1]
                val bx = g.vertices[off + ((e + 1) % n) * 2]
                val by = g.vertices[off + ((e + 1) % n) * 2 + 1]
                if (abs(ax - bx) > 0.5f && abs(ay - by) > 0.5f) {
                    axisAligned = false
                    break
                }
            }
            if (!axisAligned) continue
            if (boxes.any {
                it.x1 <= x1 + 1f && it.y1 <= y1 + 1f && it.x2 >= x2 - 1f && it.y2 >= y2 - 1f
            }) continue
            boxes.add(FrameBox(x1, y1, x2, y2))
        }
        return outermost(boxes)
    }

    /** 四条独立线段拼成的矩形：上下两条水平长线 + 左右两条竖直长线。 */
    private fun framesFromLines(g: GeometryModel): List<FrameBox> {
        class H(val at: Float, val x1: Float, val x2: Float)
        class V(val at: Float, val y1: Float, val y2: Float)
        val horiz = ArrayList<H>()
        val vert = ArrayList<V>()
        for (i in 0 until g.entityCount) {
            if (g.typeOf(i) != EntityType.LINE) continue
            val off = g.entityOffsets[i]
            if (g.entityCounts[i] < 2) continue
            val x1 = g.vertices[off]
            val y1 = g.vertices[off + 1]
            val x2 = g.vertices[off + 2]
            val y2 = g.vertices[off + 3]
            val dx = abs(x2 - x1)
            val dy = abs(y2 - y1)
            if (dy <= 0.5f && dx >= 150f) horiz.add(H(y1, min(x1, x2), max(x1, x2)))
            else if (dx <= 0.5f && dy >= 100f) vert.add(V(x1, min(y1, y2), max(y1, y2)))
        }
        // 竖线按 x 坐标分桶（半毫米一格）：图框竖边只需查邻近几格，
        // 避免「每条横线扫全部竖线」在几万线段图纸上退化成 O(h·v)。
        val bucket = HashMap<Int, ArrayList<V>?>(vert.size * 2)
        for (v in vert) {
            val k = Math.round(v.at * 2f)
            bucket.getOrPut(k) { ArrayList(2) }!!.add(v)
        }
        fun vertNear(x: Float): V? {
            val k0 = Math.round(x * 2f)
            for (d in -4..4) {
                val list = bucket[k0 + d] ?: continue
                for (v in list) if (abs(v.at - x) < 2f) return v
            }
            return null
        }
        fun hasVertNear(x: Float, yLo: Float, yHi: Float, skip: V?): Boolean {
            val k0 = Math.round(x * 2f)
            for (d in -4..4) {
                val list = bucket[k0 + d] ?: continue
                for (v in list) {
                    if (v !== skip && abs(v.at - x) < 2f &&
                        abs(v.y1 - yLo) < 2f && abs(v.y2 - yHi) < 2f
                    ) return true
                }
            }
            return false
        }
        val boxes = ArrayList<FrameBox>()
        for (top in horiz) {
            if (top.x2 - top.x1 < 200f) continue
            val bottom = horiz.firstOrNull { b ->
                b !== top && abs(b.at - top.at) >= 100f && abs(b.at - top.at) <= 1200f &&
                    abs(b.x1 - top.x1) < 2f && abs(b.x2 - top.x2) < 2f
            } ?: continue
            val left = vertNear(top.x1)?.takeIf {
                abs(it.y1 - bottom.at) < 2f && abs(it.y2 - top.at) < 2f
            } ?: continue
            if (!hasVertNear(top.x2, bottom.at, top.at, left)) continue
            val w = top.x2 - top.x1
            val h = top.at - bottom.at
            val ratio = w / h
            if (!((ratio >= 1.15f && ratio <= 1.85f) || (ratio >= 0.54f && ratio <= 0.87f))) continue
            val box = FrameBox(top.x1, bottom.at, top.x2, top.at)
            if (boxes.any {
                it.x1 <= box.x1 + 1f && it.y1 <= box.y1 + 1f &&
                    it.x2 >= box.x2 - 1f && it.y2 >= box.y2 - 1f
            }) continue
            boxes.add(box)
        }
        return outermost(boxes)
    }

    /** 兜底聚类：把相邻实体并查成组，近似等大的多组即并排图纸。 */
    private fun framesFromClusters(g: GeometryModel): List<FrameBox> {
        // 兜底聚类是给「图框被打散成散线」的轻量图纸用的启发式；
        // 数万实体的详图必然已是单张图纸，跑一遍并查集只会白烧秒级时间。
        if (g.entityCount > CLUSTER_LIMIT) return emptyList()
        val texts = HashMap<Int, TextEntity>()
        for (t in g.textEntities) if (!texts.containsKey(t.entityIndex)) texts[t.entityIndex] = t
        val boxes = ArrayList<FrameBox>()
        for (i in 0 until g.entityCount) {
            val b = entityBox(g, i, texts) ?: continue
            if (b.width > 3000f || b.height > 2000f) continue
            boxes.add(FrameBox(b.minX, b.minY, b.maxX, b.maxY))
        }
        if (boxes.size < 20) return emptyList()
        val cell = 10f
        val cells = HashMap<Long, ArrayList<Int>>()
        fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
        for (idx in boxes.indices) {
            val b = boxes[idx]
            val cx1 = kotlin.math.floor(b.x1 / cell).toInt()
            val cx2 = kotlin.math.floor(b.x2 / cell).toInt()
            val cy1 = kotlin.math.floor(b.y1 / cell).toInt()
            val cy2 = kotlin.math.floor(b.y2 / cell).toInt()
            var cx = cx1
            while (cx <= cx2 && cx - cx1 < 400) {
                var cy = cy1
                while (cy <= cy2 && cy - cy1 < 400) {
                    cells.getOrPut(key(cx, cy)) { ArrayList() }.add(idx)
                    cy++
                }
                cx++
            }
        }
        val parent = IntArray(boxes.size) { it }
        fun find(a: Int): Int {
            var r = a
            while (parent[r] != r) r = parent[r]
            return r
        }
        for (list in cells.values) {
            for (k in 1 until list.size) {
                val ra = find(list[0])
                val rb = find(list[k])
                if (ra != rb) parent[ra] = rb
            }
        }
        val groups = HashMap<Int, FloatArray>()
        for (idx in boxes.indices) {
            val r = find(idx)
            val b = boxes[idx]
            val gb = groups[r]
            if (gb == null) {
                groups[r] = floatArrayOf(b.x1, b.y1, b.x2, b.y2)
            } else {
                if (b.x1 < gb[0]) gb[0] = b.x1
                if (b.y1 < gb[1]) gb[1] = b.y1
                if (b.x2 > gb[2]) gb[2] = b.x2
                if (b.y2 > gb[3]) gb[3] = b.y2
            }
        }
        val sheets = groups.values
            .map { FrameBox(it[0], it[1], it[2], it[3]) }
            .filter { it.width >= 150f && it.height >= 100f }
        if (sheets.size < 2) return emptyList()
        val ws = sheets.map { it.width }
        val hs = sheets.map { it.height }
        fun near(v: List<Float>, tol: Float): Boolean =
            v.max() / max(0.01f, v.min()) <= tol
        if (!near(ws, 1.35f) || !near(hs, 1.35f)) return emptyList()
        return sheets
    }

    /** 只保留最外层矩形：图纸内框嵌套在外框里时丢弃内框。 */
    private fun outermost(boxes: List<FrameBox>): List<FrameBox> =
        boxes.filterIndexed { i, b ->
            !boxes.withIndex().any { (j, o) ->
                i != j && o.x1 <= b.x1 + 1f && o.x2 >= b.x2 - 1f &&
                    o.y1 <= b.y1 + 1f && o.y2 >= b.y2 - 1f &&
                    (o.x2 - o.x1) * (o.y2 - o.y1) > (b.x2 - b.x1) * (b.y2 - b.y1) + 1f
            }
        }

    /** 单实体包围盒：文字用估算框，INSERT 无范围（由块引用变换另行判定）。 */
    private fun entityBox(g: GeometryModel, index: Int, texts: Map<Int, TextEntity>): BoundingBox? {
        return when (g.typeOf(index)) {
            EntityType.TEXT, EntityType.MTEXT -> texts[index]?.let(::textBox)
            EntityType.INSERT -> null
            else -> g.boundsOf(index).takeIf { !it.isEmpty }
        }
    }

    /** 文字估算框：CJK 按全宽、拉丁按 0.62 字高，随旋转与对齐偏移。 */
    private fun textBox(t: TextEntity): BoundingBox {
        val h = if (t.height > 0f) t.height else 2.5f
        var cjk = 0
        var latin = 0
        for (ch in t.content) if (isCjk(ch)) cjk++ else latin++
        val est = h * (cjk * 1.05f + latin * 0.62f) * t.widthFactor
        val w = if (t.fitWidth > 0f) t.fitWidth else max(1f, est)
        val x0 = when (t.align) {
            1 -> -w / 2f
            2 -> -w
            else -> 0f
        }
        val c = cos(t.rotation)
        val s = sin(t.rotation)
        val xs = floatArrayOf(x0, x0 + w, x0, x0 + w)
        val ys = floatArrayOf(0f, 0f, h, h)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in 0 until 4) {
            val rx = xs[i] * c - ys[i] * s + t.insertX
            val ry = xs[i] * s + ys[i] * c + t.insertY
            if (rx < minX) minX = rx
            if (rx > maxX) maxX = rx
            if (ry < minY) minY = ry
            if (ry > maxY) maxY = ry
        }
        return BoundingBox(minX, minY, maxX, maxY)
    }

    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return (c in 0x2E80..0x9FFF) || (c in 0xF900..0xFAFF) || (c in 0xFF00..0xFFEF)
    }

    /** 实体盒与图框的实重叠判定：零宽/高几何（图框边线）允许细条重叠。 */
    private fun overlaps(b: BoundingBox, f: FrameBox): Boolean {
        val ox = min(b.maxX, f.x2) - max(b.minX, f.x1)
        val oy = min(b.maxY, f.y2) - max(b.minY, f.y1)
        if (ox < -CLIP_PAD || oy < -CLIP_PAD) return false
        val wide = (b.maxX - b.minX) > 1f && ox < 0.75f
        val tall = (b.maxY - b.minY) > 1f && oy < 0.75f
        return !wide && !tall
    }

    /** 按图框筛选实体与 INSERT，构建独立紧凑几何的页面。 */
    private fun buildPage(model: DrawingModel, f: FrameBox, name: String): LayoutPage {
        val g = model.geometry
        val texts = HashMap<Int, TextEntity>()
        for (t in g.textEntities) if (!texts.containsKey(t.entityIndex)) texts[t.entityIndex] = t
        val insertByEntity = HashMap<Int, InsertRecord>()
        for (ins in model.inserts) insertByEntity[ins.entityIndex] = ins

        val sel = ArrayList<Int>(g.entityCount)
        for (i in 0 until g.entityCount) {
            val box: BoundingBox? = if (g.typeOf(i) == EntityType.INSERT) {
                val ins = insertByEntity[i]
                if (ins == null) null
                else {
                    val block = model.blocks[ins.blockName]
                    if (block == null) null else transformedBlockBox(ins, block)
                }
            } else {
                entityBox(g, i, texts)
            }
            if (box != null && overlaps(box, f)) sel.add(i)
        }

        val indexMap = IntArray(g.entityCount) { -1 }
        for (k in sel.indices) indexMap[sel[k]] = k

        val verts = ArrayList<Float>(sel.size * 4)
        val types = ArrayList<Int>(sel.size)
        val offsets = ArrayList<Int>(sel.size)
        val counts = ArrayList<Int>(sel.size)
        val layerIds = ArrayList<Int>(sel.size)
        val colors = ArrayList<Int>(sel.size)
        val widths = ArrayList<Float>(sel.size)
        val lts = ArrayList<Int>(sel.size)
        val hasLt = g.linetypeIds.size == g.entityCount
        for (k in sel.indices) {
            val old = sel[k]
            val off = g.entityOffsets[old]
            val n = g.entityCounts[old]
            offsets.add(verts.size)
            for (j in off until off + n * 2) verts.add(g.vertices[j])
            types.add(g.entityTypes[old])
            counts.add(n)
            layerIds.add(g.layerIds[old])
            colors.add(g.colorIndices[old])
            widths.add(g.lineWidths[old])
            lts.add(if (hasLt) g.linetypeIds[old] else 0)
        }
        val pageTexts = ArrayList<TextEntity>()
        for (t in g.textEntities) {
            // 块展开文字可能带 -1 实体索引，越界时跳过
            val ni = if (t.entityIndex in 0 until g.entityCount) indexMap[t.entityIndex] else -1
            if (ni >= 0) pageTexts.add(t.copy(entityIndex = ni))
        }
        val pageInserts = ArrayList<InsertRecord>()
        for (ins in model.inserts) {
            val ni = if (ins.entityIndex in 0 until g.entityCount) indexMap[ins.entityIndex] else -1
            if (ni >= 0) pageInserts.add(ins.copy(entityIndex = ni))
        }
        val pageHatches = ArrayList<HatchLoops>()
        for (h in g.hatchLoops) {
            val ni = if (h.entityIndex in 0 until g.entityCount) indexMap[h.entityIndex] else -1
            if (ni >= 0) pageHatches.add(h.copy(entityIndex = ni))
        }

        val geometry = GeometryModel(
            vertices = verts.toFloatArray(),
            entityTypes = types.toIntArray(),
            entityOffsets = offsets.toIntArray(),
            entityCounts = counts.toIntArray(),
            layerIds = layerIds.toIntArray(),
            colorIndices = colors.toIntArray(),
            lineWidths = widths.toFloatArray(),
            textEntities = pageTexts,
            linetypeIds = lts.toIntArray(),
            hatchLoops = pageHatches,
        )
        return LayoutPage(name, geometry, pageInserts, BoundingBox(f.x1, f.y1, f.x2, f.y2))
    }
}

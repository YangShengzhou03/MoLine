package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.Attrib
import com.yangshengzhou.moline.core.BlockDefinition
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.FrameSplitter
import com.yangshengzhou.moline.core.HatchPattern
import com.yangshengzhou.moline.core.HatchPatternLine
import com.yangshengzhou.moline.core.LayoutPage
import com.yangshengzhou.moline.core.TextRun
import com.yangshengzhou.moline.core.encodeTrueColor
import java.io.File
import java.io.Reader
import java.io.StringReader
import java.nio.charset.Charset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * DXF ASCII 解析器：覆盖 ENTITIES 与 BLOCKS 段的公共子集（R12 起）。
 * 只读文本；产出与 parser-dwg 相同的紧凑几何格式。
 * 支持实体：LINE / CIRCLE / ARC / LWPOLYLINE / POLYLINE(+VERTEX) / TEXT / MTEXT /
 * INSERT / ELLIPSE / SPLINE / SOLID / 3DFACE / DIMENSION（按匿名块展开）。
 *
 * 实现：流式两遍扫描。
 *  - 第一遍：HEADER 范围 + TABLES 图层表 + BLOCKS 块定义
 *  - 第二遍：ENTITIES 逐实体构建几何（POLYLINE 顶点在流内合并）
 * 不把整个 DXF 读成 String、也不缓存全部实体记录，避免大图纸 OOM。
 */
class DxfParser private constructor(private val openReader: () -> Reader) {

    constructor(text: String) : this({ StringReader(text) })

    constructor(file: File, charset: Charset) : this({ file.reader(charset) })

    fun parse(): DrawingModel {
        val start = System.currentTimeMillis()
        auxEntities.clear()
        ltNames.clear()
        ltPatterns.clear()
        ltPatterns.add(EMPTY_PATTERN) // 序号 0 恒为实线
        styleInfos.clear()

        val builder = GeometryBuilder()
        val blocks = LinkedHashMap<String, BlockDefinition>()
        var skipped = 0

        // 官方图纸范围：DXF HEADER 的 $EXTMIN/$EXTMAX（AutoCAD/导出器维护，
        // 排除坐标远离主区的残留实体，顶点包围盒会把主内容压成一个点）。
        val ext = openReader().use { readExtBounds(it) }

        // 图层表：名字 → ACI 颜色（实体无 62 组码即 ByLayer 时取此色）。
        // LinkedHashMap 保持 TABLES 顺序，并预先注册到 builder，
        // 避免首个实体的实体色被误记为图层色。
        val layerColors = LinkedHashMap<String, Int>()
        val layerLinetypes = HashMap<String, Int>()

        // 第一遍：TABLES 图层/线型/样式 + BLOCKS 块定义（ENTITY 级递归由渲染层展开）
        openReader().use { reader ->
            var blockName: String? = null
            var blockBaseX = 0f
            var blockBaseY = 0f
            var blockBuilder: GeometryBuilder? = null
            // R12/AC1006 的模型空间内容写在 BLOCKS 段的 *MODEL_SPACE 块内
            // （ENTITIES 段为空），需并入主几何而非登记为块定义。
            var blockIsModelSpace = false

            // 部分导出器（LibreDWG）会漏写 ENDBLK，靠下一个 BLOCK 或段尾兜底收尾
            fun finishBlock() {
                val name = blockName
                val inner = blockBuilder
                if (!name.isNullOrEmpty() && inner != null && !blockIsModelSpace) {
                    blocks[name] = BlockDefinition(name, blockBaseX, blockBaseY, inner.buildBlockModel())
                }
                blockName = null
                blockBuilder = null
                blockIsModelSpace = false
            }

            forEachRecord(reader) { rec ->
                when (rec.section) {
                    Section.TABLES -> when (rec.type) {
                        "LAYER" -> {
                            val name = rec.str(2) ?: return@forEachRecord
                            val c = rec.int(62)
                            if (c != null && c > 0 && !layerColors.containsKey(name)) layerColors[name] = c
                            // 图层线型（组码 6，缺省 CONTINUOUS = 实线）
                            rec.str(6)?.let { layerLinetypes[name] = ltNameToId(it) }
                        }
                        "LTYPE" -> {
                            val name = rec.str(2) ?: return@forEachRecord
                            val items = rec.allFloats(49)
                            if (items.size < 2) {
                                ltNames[name.uppercase()] = 0
                            } else {
                                ltNames[name.uppercase()] = ltPatterns.size
                                ltPatterns.add(items.toFloatArray())
                            }
                        }
                        "STYLE" -> {
                            val name = rec.str(2) ?: return@forEachRecord
                            styleInfos[name.uppercase()] = StyleInfo(
                                obliqueSkew = obliqueToSkew(rec.float(50) ?: 0f),
                                fontHint = fontHintOf(rec.str(3)),
                                widthFactor = rec.float(41) ?: 1f,
                                fontFile = (rec.str(3) ?: "").trim(),
                                bigFontFile = (rec.str(4) ?: "").trim(),
                            )
                        }
                    }
                    Section.BLOCKS -> when (rec.type) {
                        "BLOCK" -> {
                            finishBlock()
                            blockName = rec.str(2) ?: ""
                            blockBaseX = rec.float(10) ?: 0f
                            blockBaseY = rec.float(20) ?: 0f
                            blockIsModelSpace = blockName.equals("*MODEL_SPACE", true) ||
                                blockName.equals("\$MODEL_SPACE", true)
                            // 模型空间块直接写入主几何；其余块登记为块定义
                            blockBuilder = if (blockIsModelSpace) builder else GeometryBuilder(1 shl 6)
                        }
                        "ENDBLK" -> finishBlock()
                        else -> {
                            // R12/AC1006 导出器的块链常断裂：模型空间实体被写在
                            // ENDBLK 之后，此时 blockBuilder 为空。并入主几何，
                            // 避免整图实体丢失（R2000+ 块链完整，不会走到此分支）。
                            val inner = blockBuilder ?: builder
                            val ok = buildEntity(inner, rec, layerColors, layerLinetypes)
                            if (!ok) skipped++
                        }
                    }
                    else -> {}
                }
            }
            finishBlock()
        }
        for ((name, c) in layerColors) builder.layerIndex(name, c, false)

        // 第二遍：ENTITIES 段；67=1 为图纸空间实体，按 410 布局名分组建为布局页签，
        // 模型空间实体照常进主几何
        val layoutBuilders = LinkedHashMap<String, GeometryBuilder>()
        // 当前展开中的 INSERT 实体索引：其后 ATTRIB 归属该引用，SEQEND 或下一实体关闭。
        var openInsert = -1

        fun handleEntity(rec: EntityRecord) {
            if (rec.type == "ATTRIB") {
                if (openInsert >= 0) {
                    val tag = rec.str(2).orEmpty()
                    if (tag.isNotEmpty()) {
                        builder.addAttrib(
                            openInsert,
                            Attrib(
                                tag = tag,
                                value = rec.str(1).orEmpty(),
                                x = rec.float(10) ?: 0f,
                                y = rec.float(20) ?: 0f,
                                height = rec.float(40) ?: 0f,
                                rotation = rec.float(50) ?: 0f,
                                invisible = ((rec.int(70) ?: 0) and 2) != 0,
                            ),
                        )
                    }
                }
                return
            }
            if (rec.int(67) == 1) {
                openInsert = -1
                val name = rec.str(410)?.trim()?.takeIf { it.isNotEmpty() } ?: "Layout1"
                val lb = layoutBuilders.getOrPut(name) {
                    val b = GeometryBuilder()
                    // 预注册与模型空间相同顺序的图层表，保证布局图层序号与 model.layers 对齐
                    for ((ln, c) in layerColors) b.layerIndex(ln, c, false)
                    b
                }
                val ok = buildEntity(lb, rec, layerColors, layerLinetypes, allowAux = false)
                if (!ok) skipped++
                return
            }
            val ok = buildEntity(builder, rec, layerColors, layerLinetypes)
            if (!ok) skipped++
            openInsert = if (ok && (rec.type == "INSERT" || rec.type == "ACAD_TABLE" || rec.type == "TABLE")) {
                builder.entityCount - 1
            } else {
                // SEQEND 或任意非属性实体结束当前引用
                -1
            }
        }

        openReader().use { reader ->
            var pendingPolyline: EntityRecord? = null
            val normal = ArrayList<Pair<Int, String>>()
            val control = ArrayList<Pair<Int, String>>()

            fun flushPolyline() {
                val rec = pendingPolyline ?: return
                val pts = if (normal.isNotEmpty()) normal else control
                val groups = ArrayList<Pair<Int, String>>(rec.groups.size + pts.size)
                // 丢弃 POLYLINE 头部的 10/20/30 占位组码，避免混入假顶点
                for (g in rec.groups) if (g.first != 10 && g.first != 20 && g.first != 30) groups.add(g)
                groups.addAll(pts)
                handleEntity(EntityRecord(rec.section, "POLYLINE", groups))
                pendingPolyline = null
                normal.clear()
                control.clear()
            }

            forEachRecord(reader) { rec ->
                if (rec.section != Section.ENTITIES) return@forEachRecord
                when (rec.type) {
                    "POLYLINE" -> {
                        flushPolyline()
                        pendingPolyline = rec
                    }
                    "VERTEX" -> {
                        if (pendingPolyline == null) return@forEachRecord
                        val target = if ((rec.int(70) ?: 0) and 32 == 0) normal else control
                        target.add(10 to (rec.str(10) ?: "0"))
                        target.add(20 to (rec.str(20) ?: "0"))
                        // 凸度逐点保留，缺省 0 占位以保证与顶点对齐
                        target.add(42 to (rec.str(42) ?: "0"))
                    }
                    "SEQEND" -> {
                        flushPolyline()
                        openInsert = -1
                    }
                    else -> {
                        flushPolyline()
                        handleEntity(rec)
                    }
                }
            }
            flushPolyline()
        }
        // RAY/XLINE/POINT 需要全局边界做裁剪/标记尺寸，此时补加（不参与边界计算）
        appendAuxEntities(builder)
        val layouts = layoutBuilders.mapNotNull { (name, lb) ->
            val geo = lb.buildGeometryOnly()
            if (geo.entityCount == 0) return@mapNotNull null
            val b = lb.boundsSnapshot().takeIf { !it.isEmpty } ?: BoundingBox(0f, 0f, 1f, 1f)
            LayoutPage(name, geo, lb.insertBlocks.toList(), b)
        }
        val duration = System.currentTimeMillis() - start
        val model = builder.buildWithSkipped(blocks, duration, skipped, ltPatterns.toList())
        val validExt = ext != null && isValidExt(ext)
        // 模型空间含多张并排图框时按图框分页（与 HiCAD 一致，替代布局页签）
        val framePages = FrameSplitter.split(model)
        return DrawingModel(
            geometry = model.geometry,
            layers = model.layers,
            blocks = model.blocks,
            inserts = model.inserts,
            bounds = if (validExt) ext else model.bounds,
            extBounds = if (validExt) ext else null,
            skippedCount = model.skippedCount,
            stats = model.stats,
            linetypes = model.linetypes,
            layouts = if (framePages.isNotEmpty()) framePages else layouts,
        )
    }

    /** 从 HEADER 段读取 $EXTMIN/$EXTMAX（各自 10/20 组码），缺失或非法返回 null。 */
    private fun readExtBounds(reader: Reader): BoundingBox? {
        val pairs = PairReader(reader)
        var minX = Float.NaN; var minY = Float.NaN
        var maxX = Float.NaN; var maxY = Float.NaN
        var variable = ""
        var inHeader = false
        while (true) {
            val (code, value) = pairs.next() ?: break
            when (code) {
                0 -> when (value) {
                    "SECTION" -> {
                        val p = pairs.next()
                        inHeader = p != null && p.first == 2 && p.second == "HEADER"
                        if (p != null) pairs.pushBack(p)
                    }
                    "ENDSEC" -> {
                        if (inHeader) break
                        inHeader = false
                    }
                    else -> inHeader = false
                }
                9 -> if (inHeader) variable = value
                10 -> if (inHeader) when (variable) {
                    "\$EXTMIN" -> minX = value.toFloatOrNull() ?: Float.NaN
                    "\$EXTMAX" -> maxX = value.toFloatOrNull() ?: Float.NaN
                }
                20 -> if (inHeader) when (variable) {
                    "\$EXTMIN" -> minY = value.toFloatOrNull() ?: Float.NaN
                    "\$EXTMAX" -> maxY = value.toFloatOrNull() ?: Float.NaN
                }
            }
        }
        if (minX.isNaN() || minY.isNaN() || maxX.isNaN() || maxY.isNaN()) return null
        return BoundingBox(minX, minY, maxX, maxY)
    }

    private fun isValidExt(b: BoundingBox): Boolean {
        val w = b.maxX - b.minX
        val h = b.maxY - b.minY
        return w > 0f && h > 0f && w.isFinite() && h.isFinite()
    }

    /** 补加暂存辅助实体：RAY/XLINE 裁剪到当前边界并外扩 10%，POINT 画小十字标记。 */
    private fun appendAuxEntities(b: GeometryBuilder) {
        if (auxEntities.isEmpty()) return
        val bounds = b.boundsSnapshot()
        if (bounds.isEmpty) return
        val diag = maxOf(
            bounds.maxX - bounds.minX,
            bounds.maxY - bounds.minY,
        ).coerceAtLeast(1f)
        val pad = diag * 0.1f
        val box = floatArrayOf(
            bounds.minX - pad, bounds.minY - pad,
            bounds.maxX + pad, bounds.maxY + pad,
        )
        for (aux in auxEntities) {
            when (aux.kind) {
                0, 1 -> {
                    // RAY：基点向方向延伸；XLINE：双向延伸；再裁剪到外扩边界盒
                    val len = diag * 2f + pad
                    val seg = if (aux.kind == 0) {
                        clipSegment(aux.px, aux.py, aux.px + aux.dx * len, aux.py + aux.dy * len, box)
                    } else {
                        clipSegment(aux.px - aux.dx * len, aux.py - aux.dy * len, aux.px + aux.dx * len, aux.py + aux.dy * len, box)
                    } ?: continue
                    if (seg[0] == seg[2] && seg[1] == seg[3]) continue
                    b.addGeometry(EntityType.LINE, aux.layer, aux.color, aux.width, seg, inBounds = false, linetype = aux.linetype)
                }
                else -> {
                    // 十字标记：臂长取图幅对角线的 0.8%
                    val s = diag * 0.008f
                    b.addGeometry(EntityType.LINE, aux.layer, aux.color, aux.width, floatArrayOf(aux.px - s, aux.py, aux.px + s, aux.py), linetype = aux.linetype)
                    b.addGeometry(EntityType.LINE, aux.layer, aux.color, aux.width, floatArrayOf(aux.px, aux.py - s, aux.px, aux.py + s), linetype = aux.linetype)
                }
            }
        }
    }

    /** Liang-Barsky 线段裁剪：box=[minX,minY,maxX,maxY]，完全在外返回 null。 */
    private fun clipSegment(px: Float, py: Float, qx: Float, qy: Float, box: FloatArray): FloatArray? {
        var t0 = 0f
        var t1 = 1f
        val dx = qx - px
        val dy = qy - py
        for (i in 0 until 4) {
            val p: Float
            val q: Float
            when (i) {
                0 -> { p = -dx; q = px - box[0] }
                1 -> { p = dx; q = box[2] - px }
                2 -> { p = -dy; q = py - box[1] }
                else -> { p = dy; q = box[3] - py }
            }
            if (p == 0f) {
                if (q < 0f) return null
            } else {
                val r = q / p
                if (p < 0f) {
                    if (r > t1) return null
                    if (r > t0) t0 = r
                } else {
                    if (r < t0) return null
                    if (r < t1) t1 = r
                }
            }
        }
        return floatArrayOf(px + dx * t0, py + dy * t0, px + dx * t1, py + dy * t1)
    }

    // ---- 实体几何构建 ----

    /** 暂不支持裁剪的辅助实体：RAY/XLINE 待边界已知后裁剪，POINT 以小十字标记渲染。 */
    private data class AuxEntity(
        val kind: Int, // 0=ray 1=xline 2=point
        val layer: Int,
        val color: Int,
        val width: Float,
        val linetype: Int,
        val px: Float,
        val py: Float,
        val dx: Float,
        val dy: Float,
    )

    private val auxEntities = ArrayList<AuxEntity>()

    // ---- TABLES 旁路表（LTYPE / STYLE）----

    /** STYLE 表条目：倾斜换算、字族提示、样式级字宽因子。 */
    private class StyleInfo(
        val obliqueSkew: Float,
        val fontHint: Int,
        val widthFactor: Float,
        val fontFile: String,
        val bigFontFile: String,
    )

    /** 线型名（大写）→ 线型表序号；CONTINUOUS/BYLAYER/BYBLOCK 与缺失项都映射到 0（实线）。 */
    private val ltNames = HashMap<String, Int>()

    /** 线型表：序号 → 49 组码段长序列（正=实线段 / 负=空段 / 0=点）；序号 0 = 实线。 */
    private val ltPatterns = ArrayList<FloatArray>()

    /** 文字样式名（大写）→ 条目。 */
    private val styleInfos = HashMap<String, StyleInfo>()

    private val EMPTY_PATTERN = FloatArray(0)

    private fun ltNameToId(name: String): Int = when (name.uppercase()) {
        "CONTINUOUS", "BYLAYER", "BYBLOCK" -> 0
        else -> ltNames[name.uppercase()] ?: 0
    }

    /** DXF 倾斜角（度）→ textSkewX（负值向右倾，与 AutoCAD 正角一致）。 */
    private fun obliqueToSkew(deg: Float): Float {
        if (deg == 0f) return 0f
        val skew = -Math.tan(Math.toRadians(deg.toDouble())).toFloat()
        return skew.coerceIn(-0.75f, 0.75f)
    }

    /** SHX/TTF 文件名 → 字族提示：roman、serif、衬线系 → 1，italic/gbeitc → 2，其余 0。 */
    private fun fontHintOf(fontFile: String?): Int {
        val f = (fontFile ?: "").lowercase()
        return when {
            "italic" in f || "itc" in f -> 2
            listOf("roman", "serif", "times", "georgia", "garamond", "century", "book").any { it in f } -> 1
            else -> 0
        }
    }

    private fun buildEntity(
        b: GeometryBuilder,
        rec: EntityRecord,
        layerColors: Map<String, Int>,
        layerLinetypes: Map<String, Int>,
        allowAux: Boolean = true,
    ): Boolean {
        val type = rec.type
        val layerName = rec.str(8) ?: "0"
        // 真彩色（组码 420，DWG 经转换同样输出）优先；否则 62 组码缺失 = ByLayer，取图层表颜色；再缺失按 7（近黑）
        val color = rec.int(420)?.takeIf { it >= 0 }?.let { encodeTrueColor(it) }
            ?: rec.int(62) ?: layerColors[layerName] ?: 7
        val width = rec.float(370) ?: 0f
        // 图层色必须用 TABLES 的 62，实体色只记录到实体上，避免首个实体色顶替图层色
        val layer = b.layerIndex(layerName, layerColors[layerName] ?: 7, false)
        // 线型：实体组码 6 优先，缺省用图层的；均为实线时传 0
        val lt = rec.str(6)?.let { ltNameToId(it) } ?: layerLinetypes[layerName] ?: 0
        // 本实体（含 HATCH 轮廓等展开产物）统一应用线型；实线跳过避免无谓写表
        val ltStart = b.entityCount

        // OCS 挤出方向（组码 210-230）：法向近似 +Z 时恒等，否则按任意轴算法变换到 WCS
        val ocs = ocsBasis(rec)
        fun o(pts: FloatArray): FloatArray = if (ocs == null) pts else ocsTransform(pts, ocs)
        fun oPoint(x: Float, y: Float): FloatArray = o(floatArrayOf(x, y))
        fun oRot(rot: Float): Float = if (ocs == null) rot else ocsRotate(ocs, rot)

        val ok = when (type) {
            "LINE" -> {
                val x1 = rec.float(10) ?: 0f; val y1 = rec.float(20) ?: 0f
                val x2 = rec.float(11) ?: 0f; val y2 = rec.float(21) ?: 0f
                b.addGeometry(EntityType.LINE, layer, color, width, o(floatArrayOf(x1, y1, x2, y2)))
                true
            }
            "CIRCLE" -> {
                val cx = rec.float(10) ?: 0f; val cy = rec.float(20) ?: 0f
                val r = rec.float(40) ?: 0f
                b.addGeometry(EntityType.CIRCLE, layer, color, width, o(circlePoints(cx, cy, r)))
                true
            }
            "ARC" -> {
                val cx = rec.float(10) ?: 0f; val cy = rec.float(20) ?: 0f
                val r = rec.float(40) ?: 0f
                val a0 = Math.toRadians((rec.float(50) ?: 0f).toDouble())
                val a1 = Math.toRadians((rec.float(51) ?: 360f).toDouble())
                b.addGeometry(EntityType.ARC, layer, color, width, o(arcPoints(cx, cy, r, a0, a1)))
                true
            }
            "LWPOLYLINE" -> {
                // 顶点序列含每点凸度（42），闭合标志 70&1 时末段回连首点
                val pts = flattenPolyline(vertexSequence(rec), (rec.int(70) ?: 0) and 1 == 1)
                if (pts.size >= 4) {
                    b.addGeometry(EntityType.LWPOLYLINE, layer, color, width, o(pts))
                    true
                } else false
            }
            "POLYLINE" -> {
                // 顶点已在 mergePolylines 中并入本记录（含凸度）；70=1 为闭合
                val pts = flattenPolyline(vertexSequence(rec), (rec.int(70) ?: 0) and 1 == 1)
                if (pts.size < 4) return false
                b.addGeometry(EntityType.POLYLINE, layer, color, width, o(pts))
                true
            }
            "TEXT" -> {
                val x = rec.float(10) ?: 0f; val y = rec.float(20) ?: 0f
                val h = rec.float(40) ?: 0f
                val rot = Math.toRadians((rec.float(50) ?: 0f).toDouble()).toFloat()
                val hAlign = rec.int(72) ?: 0
                val vAlign = rec.int(73) ?: 0
                val p1 = oPoint(x, y)
                // 72=3/5 为 FIT/ALIGNED 两点拉伸：插入点取两点中点，渲染时按两点距拉伸字宽
                var align = when (hAlign) { 1, 2 -> hAlign; 4 -> 1; else -> 0 }
                var verticalAlign = when (hAlign) { 0 -> 0; 4 -> 2; else -> vAlign }
                var fitWidth = 0f
                var cx = p1[0]; var cy = p1[1]
                if (hAlign == 3 || hAlign == 5) {
                    val p2 = oPoint(rec.float(11) ?: x, rec.float(21) ?: y)
                    fitWidth = sqrt((p2[0] - p1[0]).let { it * it } + (p2[1] - p1[1]).let { it * it })
                    cx = (p1[0] + p2[0]) / 2f
                    cy = (p1[1] + p2[1]) / 2f
                    align = 1
                    verticalAlign = 0
                }
                b.addText(
                    EntityType.TEXT, layer, color, decodePercentCodes(rec.str(1) ?: ""),
                    cx, cy, h, oRot(rot), align, rec.float(41) ?: styleInfos[rec.str(7)?.uppercase()]?.widthFactor ?: 1f,
                    verticalAlign, fitWidth,
                    obliqueSkew = styleInfos[rec.str(7)?.uppercase()]?.obliqueSkew ?: 0f,
                    fontHint = styleInfos[rec.str(7)?.uppercase()]?.fontHint ?: 0,
                    fontFile = styleInfos[rec.str(7)?.uppercase()]?.fontFile ?: "",
                    bigFontFile = styleInfos[rec.str(7)?.uppercase()]?.bigFontFile ?: "",
                )
                true
            }
            "MTEXT" -> {
                // 正文 = 依次拼接全部组码 3 段 + 组码 1 尾段，再剥离行内格式码；
                // 附着点 71 的水平对齐分量为 (71-1) % 3（0 左 / 1 中 / 2 右）
                val raw = StringBuilder().apply {
                    for ((c, v) in rec.groups) if (c == 3) append(v)
                    append(rec.str(1) ?: "")
                }.toString()
                val x = rec.float(10) ?: 0f; val y = rec.float(20) ?: 0f
                val h = rec.float(40) ?: 0f
                val rot = Math.toRadians((rec.float(50) ?: 0f).toDouble()).toFloat()
                // 附着点 71：水平分量 (71-1) % 3（0 左 / 1 中 / 2 右），垂直分量 (71-1) / 3（0 顶 / 1 中 / 2 底）
                val attach = (rec.int(71) ?: 1) - 1
                val st = styleInfos[rec.str(7)?.uppercase()]
                val p = oPoint(x, y)
                val runs = parseMtextRuns(raw, h)
                b.addText(
                    EntityType.MTEXT, layer, color, runs.joinToString("") { it.text },
                    p[0], p[1], h, oRot(rot), attach.mod(3), st?.widthFactor ?: 1f,
                    verticalAlign = when (attach / 3) { 0 -> 3; 1 -> 2; else -> 1 },
                    obliqueSkew = st?.obliqueSkew ?: 0f,
                    fontHint = st?.fontHint ?: 0,
                    fontFile = st?.fontFile ?: "",
                    bigFontFile = st?.bigFontFile ?: "",
                    runs = runs,
                )
                true
            }
            "INSERT" -> {
                val x = rec.float(10) ?: 0f; val y = rec.float(20) ?: 0f
                val sx = rec.float(41) ?: 1f; val sy = rec.float(42) ?: sx
                val rotation = rec.float(50) ?: 0f
                // MINSERT 阵列：DXF 规范 70=列数 71=行数 44=列距 45=行距（块局部坐标）
                val cols = maxOf(1, rec.int(70) ?: 1)
                val rows = maxOf(1, rec.int(71) ?: 1)
                val colSpacing = rec.float(44) ?: 0f
                val rowSpacing = rec.float(45) ?: 0f
                val p = oPoint(x, y) // INSERT 任意法向的块内容旋转近似为仅变换插入点
                // 插入点不代表块的实际范围，不计入边界（展开后由 BlockExpander 重算）
                b.addGeometry(EntityType.INSERT, layer, color, width, floatArrayOf(p[0], p[1], p[0], p[1]), inBounds = false)
                b.setInsertInfo(b.entityCount - 1, rec.str(2) ?: "", p[0], p[1], sx, sy, rotation, rows, cols, rowSpacing, colSpacing)
                true
            }
            "ACAD_TABLE", "TABLE" -> {
                // 表格以块引用绘制（组码 2 = 块名，与 HiCAD 一致）；明细栏属性由后续 ATTRIB 归属
                val name = rec.str(2) ?: return false
                if (name.isEmpty()) return false
                val x = rec.float(10) ?: 0f; val y = rec.float(20) ?: 0f
                val sx = rec.float(41) ?: 1f; val sy = rec.float(42) ?: sx
                val rotation = rec.float(50) ?: 0f
                val p = oPoint(x, y)
                b.addGeometry(EntityType.INSERT, layer, color, width, floatArrayOf(p[0], p[1], p[0], p[1]), inBounds = false)
                b.setInsertInfo(b.entityCount - 1, name, p[0], p[1], sx, sy, rotation)
                true
            }
            "ELLIPSE" -> {
                val cx = rec.float(10) ?: 0f; val cy = rec.float(20) ?: 0f
                val mx = rec.float(11) ?: 0f; val my = rec.float(21) ?: 0f
                if (mx == 0f && my == 0f) return false
                val ratio = rec.float(40) ?: 1f
                val t0 = (rec.float(41) ?: 0f).toDouble()
                val t1 = (rec.float(42) ?: (2.0 * Math.PI)).toDouble()
                b.addGeometry(EntityType.ELLIPSE, layer, color, width, o(ellipsePoints(cx, cy, mx, my, ratio, t0, t1)))
                true
            }
            "SPLINE" -> {
                // 优先拟合点（组码 11/21），缺失时退化为控制点多边形近似
                val fx = rec.allFloats(11); val fy = rec.allFloats(21)
                val xs = if (fx.size >= 2) fx else rec.allFloats(10)
                val ys = if (fy.size >= 2) fy else rec.allFloats(20)
                val n = minOf(xs.size, ys.size)
                if (n < 2) return false
                val pts = FloatArray(n * 2)
                for (k in 0 until n) {
                    pts[k * 2] = xs[k]
                    pts[k * 2 + 1] = ys[k]
                }
                b.addGeometry(EntityType.SPLINE, layer, color, width, o(pts))
                true
            }
            "SOLID", "TRACE" -> {
                // DXF 四角点顺序为 p1,p2,p3,p4，实心四边形实际按 p1,p2,p4,p3 交叉；渲染层闭合并填充
                val x1 = rec.float(10) ?: 0f; val y1 = rec.float(20) ?: 0f
                val x2 = rec.float(11) ?: x1; val y2 = rec.float(21) ?: y1
                val x3 = rec.float(12) ?: x1; val y3 = rec.float(22) ?: y1
                val x4 = rec.float(13) ?: x3; val y4 = rec.float(23) ?: y3
                b.addGeometry(
                    EntityType.SOLID, layer, color, width,
                    o(floatArrayOf(x1, y1, x2, y2, x4, y4, x3, y3, x1, y1)),
                )
                true
            }
            "3DFACE" -> {
                val x1 = rec.float(10) ?: 0f; val y1 = rec.float(20) ?: 0f
                val x2 = rec.float(11) ?: x1; val y2 = rec.float(21) ?: y1
                val x3 = rec.float(12) ?: x1; val y3 = rec.float(22) ?: y1
                val x4 = rec.float(13) ?: x3; val y4 = rec.float(23) ?: y3
                b.addGeometry(
                    EntityType.LWPOLYLINE, layer, color, width,
                    o(floatArrayOf(x1, y1, x2, y2, x3, y3, x4, y4, x1, y1)),
                )
                true
            }
            "LEADER" -> {
                // 引出线：10/20 顶点转折序列按折线渲染（注释内容由关联 MTEXT/TEXT 独立承载）
                val vs = vertexSequence(rec)
                if (vs.size < 2) return false
                val pts = FloatArray(vs.size * 2)
                for (k in vs.indices) {
                    pts[k * 2] = vs[k][0]
                    pts[k * 2 + 1] = vs[k][1]
                }
                b.addGeometry(EntityType.LWPOLYLINE, layer, color, width, o(pts))
                addLeaderArrow(b, layer, color, vs) { o(it) }
                true
            }
            "DIMENSION" -> {
                // 尺寸标注图形存于匿名块（组码 2，块内几何为世界坐标、基点 0），按 INSERT 展开渲染
                val blk = rec.str(2)
                if (blk.isNullOrEmpty()) return false
                // 占位点 (0,0) 不计入边界，避免污染 fit 缩放（展开后由 BlockExpander 重算边界）
                b.addGeometry(EntityType.INSERT, layer, color, width, floatArrayOf(0f, 0f, 0f, 0f), inBounds = false)
                b.setInsertInfo(b.entityCount - 1, blk, 0f, 0f, 1f, 1f, 0f)
                true
            }
            "HATCH" -> hatchOutlines(rec, b, layer, color, width, ::o)
            "OLE2FRAME", "IMAGE", "WIPEOUT" -> {
                // 光栅/OLE 对象不含可解析的矢量数据：按 HiCAD 以边框矩形 + 说明文字占位显示
                val box = placeholderBox(rec, type)
                if (box == null || box[2] - box[0] < 0.5f || box[3] - box[1] < 0.5f) return false
                val x1 = box[0]; val y1 = box[1]; val x2 = box[2]; val y2 = box[3]
                b.addGeometry(
                    EntityType.LWPOLYLINE, layer, color, width,
                    o(floatArrayOf(x1, y1, x2, y1, x2, y2, x1, y2, x1, y1)),
                )
                val label = if (type == "OLE2FRAME") {
                    "OLE 图片（内嵌对象，暂不支持显示）"
                } else {
                    "光栅图像（未内嵌，暂不支持显示）"
                }
                val hh = maxOf(0.8f, minOf(4f, (y2 - y1) * 0.12f))
                b.addText(
                    EntityType.TEXT, layer, color, label,
                    x1 + (x2 - x1) * 0.02f, y1 + (y2 - y1) * 0.5f, hh,
                    0f, 0, 1f, 0, 0f,
                )
                true
            }
            "RAY", "XLINE", "POINT" -> {
                // 暂存，待全局边界已知后裁剪渲染（见 appendAuxEntities）；
                // 块内局部坐标无法与全局边界对齐、布局空间无全局边界，直接跳过
                if (rec.section == Section.BLOCKS || !allowAux) return false
                // 暂存，待全局边界已知后裁剪渲染（见 appendAuxEntities）
                val px = rec.float(10) ?: 0f; val py = rec.float(20) ?: 0f
                val dx = rec.float(11) ?: 0f; val dy = rec.float(21) ?: 0f
                val kind = when (type) { "RAY" -> 0; "XLINE" -> 1; else -> 2 }
                val p = oPoint(px, py)
                val d = if (kind == 2) floatArrayOf(0f, 0f) else o(floatArrayOf(dx, dy))
                auxEntities.add(AuxEntity(kind, layer, color, width, lt, p[0], p[1], d[0], d[1]))
                true
            }
            else -> false
        }
        // HATCH 轮廓等单实体展开出的多条几何统一继承本实体线型
        if (ok && lt != 0) b.setEntityLinetype(ltStart, lt)
        return ok
    }

    /**
     * OCS 挤出方向（组码 210-230）→ OCS→WCS 二维基矢量。
     * 法向近似 +Z（绝大多数图纸）时返回 null 表示恒等。
     * 返回 [Ax.x, Ax.y, Ay.x, Ay.y]（任意轴算法，忽略 z 分量投影）。
     */
    private fun ocsBasis(rec: EntityRecord): FloatArray? {
        val nx = rec.float(210) ?: 0f
        val ny = rec.float(220) ?: 0f
        val nz = rec.float(230) ?: 1f
        if (nx == 0f && ny == 0f && nz > 0f) return null
        val ax: FloatArray
        if (kotlin.math.abs(nx) < 1f / 64f && kotlin.math.abs(ny) < 1f / 64f) {
            ax = floatArrayOf(nz, 0f, -nx) // Wy × N
        } else {
            ax = floatArrayOf(-ny, nx, 0f) // Wz × N
        }
        val len = sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2])
        if (len == 0f) return null
        ax[0] /= len; ax[1] /= len; ax[2] /= len
        // Ay = N × Ax
        val ayx = ny * ax[2] - nz * ax[1]
        val ayy = nz * ax[0] - nx * ax[2]
        return floatArrayOf(ax[0], ax[1], ayx, ayy)
    }

    /** 把 OCS 平面点序列变换到 WCS（忽略 z 投影）。basis=[Ax.x, Ax.y, Ay.x, Ay.y]。 */
    private fun ocsTransform(pts: FloatArray, basis: FloatArray): FloatArray {
        val out = FloatArray(pts.size)
        var i = 0
        while (i < pts.size) {
            val x = pts[i]; val y = pts[i + 1]
            out[i] = x * basis[0] + y * basis[2]
            out[i + 1] = x * basis[1] + y * basis[3]
            i += 2
        }
        return out
    }

    /** OCS 内的角度在 WCS 下的等效角度（把方向矢量经基矢量映射后取 atan2）。 */
    private fun ocsRotate(basis: FloatArray, rot: Float): Float {
        val c = cos(rot); val s = sin(rot)
        return atan2(c * basis[1] + s * basis[3], c * basis[0] + s * basis[2]).toFloat()
    }

    /**
     * HATCH 解析：收集全部边界环（polyline 路径与 line/arc/ellipse/spline 边），
     * 发出单个 HATCH 实体（顶点为全部环的并集，供包围盒/拾取），全部环登记到
     * [GeometryBuilder.addHatch]，渲染端按 EVEN_ODD 填充——外环减去孔洞，
     * 替代此前只填第 1 环、孔洞被实填的问题。
     */
    private fun hatchOutlines(
        rec: EntityRecord,
        b: GeometryBuilder,
        layer: Int,
        color: Int,
        width: Float,
        xform: (FloatArray) -> FloatArray,
    ): Boolean {
        val groups = rec.groups
        var idx = 0
        var solidFill = false
        while (idx < groups.size && groups[idx].first != 91) { // 头部：70 实心标志
            if (groups[idx].first == 70 && groups[idx].second.trim().toIntOrNull() == 1) solidFill = true
            idx++
        }
        if (idx >= groups.size) return false
        val loops = groups[idx].second.trim().toIntOrNull() ?: return false
        idx++
        val allLoops = ArrayList<FloatArray>(loops)
        for (loop in 0 until loops) {
            // 跳过环间数据（97 引用计数、330 句柄）
            while (idx < groups.size && (groups[idx].first == 97 || groups[idx].first == 330)) idx++
            if (idx >= groups.size || groups[idx].first != 92) break
            val pathType = groups[idx].second.trim().toIntOrNull() ?: 1
            idx++
            if ((pathType and 2) != 0) {
                // polyline 路径（92 位 2 置位）：72 凸度、73 闭合、93 顶点数，随后 10/20[/42]
                var closed = false
                while (idx < groups.size) {
                    when (groups[idx].first) {
                        72 -> idx++
                        73 -> {
                            closed = groups[idx].second.trim().toIntOrNull() == 1
                            idx++
                        }
                        93 -> {
                            idx++
                            break
                        }
                        else -> break
                    }
                }
                val vs = ArrayList<FloatArray>()
                while (idx < groups.size) {
                    if (groups[idx].first == 72) { // 逐顶点凸度标志
                        idx++
                        continue
                    }
                    if (groups[idx].first != 10 || idx + 1 >= groups.size) break
                    val x = groups[idx].second.trim().toFloatOrNull() ?: 0f
                    val y = groups[idx + 1].second.trim().toFloatOrNull() ?: 0f
                    idx += 2
                    var bulge = 0f
                    if (idx < groups.size && groups[idx].first == 42) {
                        bulge = groups[idx].second.trim().toFloatOrNull() ?: 0f
                        idx++
                    }
                    // 部分导出器在顶点后追加 11/21 第二点，忽略
                    if (idx + 1 < groups.size && groups[idx].first == 11 && groups[idx + 1].first == 21) {
                        idx += 2
                    }
                    vs.add(floatArrayOf(x, y, bulge))
                }
                val pts = flattenPolyline(vs, closed)
                if (pts.size >= 4) allLoops.add(xform(pts))
            } else if (idx < groups.size && groups[idx].first == 93) {
                // 边路径：93 边数，随后每边以 72 类型码开始
                val edges = groups[idx].second.trim().toIntOrNull() ?: 0
                idx++
                // 组码对为相邻扁平列表，按序推进游标读取固定结构的边数据
                fun nf(code: Int): Float? {
                    if (idx < groups.size && groups[idx].first == code) {
                        val v = groups[idx].second.trim().toFloatOrNull()
                        idx++
                        return v
                    }
                    return null
                }
                val loopPts = ArrayList<Float>(64)
                for (e in 0 until edges) {
                    if (idx >= groups.size || groups[idx].first != 72) break
                    val etype = groups[idx].second.trim().toIntOrNull() ?: 0
                    idx++
                    when (etype) {
                        1 -> { // 直线边：10,20,11,21
                            val x1 = nf(10) ?: break
                            val y1 = nf(20) ?: break
                            val x2 = nf(11) ?: break
                            val y2 = nf(21) ?: break
                            appendEdge(loopPts, xform(floatArrayOf(x1, y1, x2, y2)))
                        }
                        2 -> { // 圆弧边：10,20 圆心、40 半径、50/51 起止角（度）
                            val cx = nf(10) ?: break
                            val cy = nf(20) ?: break
                            val r = nf(40) ?: break
                            val a0 = Math.toRadians((nf(50) ?: break).toDouble())
                            val a1 = Math.toRadians((nf(51) ?: break).toDouble())
                            appendEdge(loopPts, xform(arcPoints(cx, cy, r, a0, a1)))
                        }
                        3 -> { // 椭圆边：10,20 圆心、11,21 主轴端点、40 轴比、41/42 参数（弧度）
                            val cx = nf(10) ?: break
                            val cy = nf(20) ?: break
                            val mx = nf(11) ?: break
                            val my = nf(21) ?: break
                            val ratio = nf(40) ?: break
                            val t0 = (nf(41) ?: break).toDouble()
                            val t1 = (nf(42) ?: break).toDouble()
                            appendEdge(loopPts, xform(ellipsePoints(cx, cy, mx, my, ratio, t0, t1)))
                        }
                        4 -> { // 样条边：收集 10/20 控制点为多边形近似，跳过阶数/节点/权重
                            val vs = ArrayList<FloatArray>()
                            while (idx + 1 < groups.size) {
                                val c = groups[idx].first
                                if (c == 10 && groups[idx + 1].first == 20) {
                                    val x = groups[idx].second.trim().toFloatOrNull() ?: 0f
                                    val y = groups[idx + 1].second.trim().toFloatOrNull() ?: 0f
                                    vs.add(floatArrayOf(x, y, 0f))
                                    idx += 2
                                } else if (c == 94 || c == 40 || c == 42 || c == 441) {
                                    idx++
                                } else {
                                    break
                                }
                            }
                            if (vs.size >= 2) appendEdge(loopPts, xform(flattenPolyline(vs, false)))
                        }
                        else -> break // 未知边类型，放弃剩余边避免错位
                    }
                }
                if (loopPts.size >= 6) allLoops.add(loopPts.toFloatArray())
            } else {
                break // 结构不识别，放弃剩余环，避免错位输出
            }
        }
        if (allLoops.isEmpty()) return false
        // 图案定义：75 样式、76 类型、52 旋转、41 比例、78 线数，每线 53/43/44/45/46/79/49…
        val pattern = if (solidFill) null else parseHatchPattern(groups, idx)
        // 全部环拼接为实体顶点（包围盒覆盖所有区域），环边界由侧表承载
        var total = 0
        for (lp in allLoops) total += lp.size
        val boundsPts = FloatArray(total)
        var pos = 0
        for (lp in allLoops) {
            System.arraycopy(lp, 0, boundsPts, pos, lp.size)
            pos += lp.size
        }
        val entityIndex = b.entityCount
        b.addGeometry(EntityType.HATCH, layer, color, width, boundsPts)
        b.addHatch(entityIndex, allLoops, solidFill || pattern == null, pattern)
        return true
    }

    /** 解析 HATCH 图案定义（78 之后的图案线族）。 */
    private fun parseHatchPattern(groups: List<Pair<Int, String>>, start: Int): HatchPattern? {
        var i = start
        // 环后残留的引用计数/句柄
        while (i < groups.size && (groups[i].first == 97 || groups[i].first == 330)) i++
        while (i < groups.size && (groups[i].first == 75 || groups[i].first == 76)) i++
        var rotation = 0f
        var scale = 1f
        if (i < groups.size && groups[i].first == 52) {
            rotation = groups[i].second.trim().toFloatOrNull() ?: 0f
            i++
        }
        if (i < groups.size && groups[i].first == 41) {
            scale = groups[i].second.trim().toFloatOrNull() ?: 1f
            i++
        }
        while (i < groups.size && groups[i].first == 77) i++
        if (i >= groups.size || groups[i].first != 78) return null
        val count = groups[i].second.trim().toIntOrNull() ?: 0
        i++
        if (count <= 0) return null
        val lines = ArrayList<HatchPatternLine>(count)
        for (n in 0 until count) {
            if (i >= groups.size || groups[i].first != 53) break
            val angle = groups[i].second.trim().toFloatOrNull() ?: 0f
            i++
            var ox = 0f
            var oy = 0f
            var dx = 0f
            var dy = 0f
            if (i < groups.size && groups[i].first == 43) {
                ox = groups[i].second.trim().toFloatOrNull() ?: 0f
                i++
            }
            if (i < groups.size && groups[i].first == 44) {
                oy = groups[i].second.trim().toFloatOrNull() ?: 0f
                i++
            }
            if (i < groups.size && groups[i].first == 45) {
                dx = groups[i].second.trim().toFloatOrNull() ?: 0f
                i++
            }
            if (i < groups.size && groups[i].first == 46) {
                dy = groups[i].second.trim().toFloatOrNull() ?: 0f
                i++
            }
            var dashes = FloatArray(0)
            if (i < groups.size && groups[i].first == 79) {
                val dc = groups[i].second.trim().toIntOrNull() ?: 0
                i++
                if (dc > 0) {
                    dashes = FloatArray(dc)
                    for (d in 0 until dc) {
                        if (i < groups.size && groups[i].first == 49) {
                            dashes[d] = groups[i].second.trim().toFloatOrNull() ?: 0f
                            i++
                        }
                    }
                }
            }
            lines.add(HatchPatternLine(angle, ox, oy, dx, dy, dashes))
        }
        if (lines.isEmpty()) return null
        // 烘焙图案旋转与比例：角度相加，原点/间距向量旋转并缩放，虚线段长按比例缩放
        val rotRad = Math.toRadians(rotation.toDouble())
        val cr = cos(rotRad).toFloat()
        val sr = sin(rotRad).toFloat()
        val baked = ArrayList<HatchPatternLine>(lines.size)
        for (pl in lines) {
            baked.add(
                HatchPatternLine(
                    angle = pl.angle + rotation,
                    originX = (pl.originX * cr - pl.originY * sr) * scale,
                    originY = (pl.originX * sr + pl.originY * cr) * scale,
                    offsetX = (pl.offsetX * cr - pl.offsetY * sr) * scale,
                    offsetY = (pl.offsetX * sr + pl.offsetY * cr) * scale,
                    dashes = FloatArray(pl.dashes.size) { kotlin.math.abs(pl.dashes[it] * scale) },
                ),
            )
        }
        return HatchPattern(baked)
    }

    /** 把一段边的点追加到环点列，跳过与环末点重复的连接点。 */
    private fun appendEdge(dst: ArrayList<Float>, seg: FloatArray) {
        if (seg.size < 4) return
        var start = 0
        if (dst.size >= 2) {
            val lx = dst[dst.size - 2]
            val ly = dst[dst.size - 1]
            if (kotlin.math.abs(lx - seg[0]) < 1e-6f && kotlin.math.abs(ly - seg[1]) < 1e-6f) start = 2
        }
        var i = start
        while (i + 1 < seg.size) {
            dst.add(seg[i]); dst.add(seg[i + 1]); i += 2
        }
    }

    /**
     * LEADER 箭头：首点为箭头尖端，沿首段方向画实心三角。
     * 尺寸取整条引线长度的 6%（限制在 0.5~5 世界单位），避免随图纸量级失真。
     */
    private fun addLeaderArrow(
        b: GeometryBuilder,
        layer: Int,
        color: Int,
        vs: List<FloatArray>,
        o: (FloatArray) -> FloatArray,
    ) {
        if (vs.size < 2) return
        val x0 = vs[0][0]; val y0 = vs[0][1]
        val x1 = vs[1][0]; val y1 = vs[1][1]
        var dx = x1 - x0; var dy = y1 - y0
        val segLen = sqrt(dx * dx + dy * dy)
        if (segLen < 1e-6f) return
        dx /= segLen; dy /= segLen
        var total = 0f
        for (k in 1 until vs.size) {
            val ax = vs[k][0] - vs[k - 1][0]
            val ay = vs[k][1] - vs[k - 1][1]
            total += sqrt(ax * ax + ay * ay)
        }
        val al = (total * 0.06f).coerceIn(0.5f, 5f)
        val aw = al * 0.4f
        val px = -dy; val py = dx
        val bx = x0 + dx * al; val by = y0 + dy * al
        b.addGeometry(
            EntityType.SOLID, layer, color, 0f,
            o(floatArrayOf(
                x0, y0,
                bx + px * aw, by + py * aw,
                bx - px * aw, by - py * aw,
                x0, y0,
            )),
        )
    }

    /**
     * 顺序扫描组码提取顶点序列：10/20 为坐标对，42 为该点凸度（tan(θ/4)，缺省 0）。
     * 适用于 LWPOLYLINE、旧式 POLYLINE 合并记录与 LEADER。
     */
    private fun vertexSequence(rec: EntityRecord): List<FloatArray> {
        val vs = ArrayList<FloatArray>()
        var x = 0f; var y = 0f; var hasX = false; var hasY = false; var bulge = 0f
        for ((c, v) in rec.groups) {
            when (c) {
                10 -> {
                    if (hasX && hasY) {
                        vs.add(floatArrayOf(x, y, bulge))
                        bulge = 0f
                    }
                    x = v.trim().toFloatOrNull() ?: 0f
                    hasX = true; hasY = false
                }
                20 -> {
                    y = v.trim().toFloatOrNull() ?: 0f
                    hasY = true
                }
                42 -> bulge = v.trim().toFloatOrNull() ?: 0f
            }
        }
        if (hasX && hasY) vs.add(floatArrayOf(x, y, bulge))
        return vs
    }

    /**
     * 折线拍平：非凸度段为直线；凸度段按圆弧插值。
     * closed 时末顶点凸度作用于回连首点的闭合段，并追加首点。
     */
    private fun flattenPolyline(vs: List<FloatArray>, closed: Boolean): FloatArray {
        if (vs.size < 2) return FloatArray(0)
        val out = ArrayList<Float>(vs.size * 2 + 64)
        val segCount = if (closed) vs.size else vs.size - 1
        for (k in 0 until segCount) {
            val p1 = vs[k]
            val p2 = vs[(k + 1) % vs.size]
            out.add(p1[0]); out.add(p1[1])
            if (p1[2] != 0f) {
                for (v in bulgeArcPoints(p1[0], p1[1], p2[0], p2[1], p1[2])) out.add(v)
            }
        }
        if (closed) {
            out.add(vs[0][0]); out.add(vs[0][1])
        } else {
            // 开放折线的末顶点没有下一段带出，需补加
            val last = vs[vs.size - 1]
            out.add(last[0]); out.add(last[1])
        }
        val pts = out.toFloatArray()
        return if (pts.size >= 4) pts else FloatArray(0)
    }

    /**
     * 凸度圆弧采样：bulge = tan(θ/4)，正值为逆时针（DXF 坐标系）。
     * 返回弧上 p1 与 p2 之间的内部点（不含两端点）。
     */
    private fun bulgeArcPoints(x1: Float, y1: Float, x2: Float, y2: Float, bulge: Float): FloatArray {
        val dx = x2 - x1; val dy = y2 - y1
        val d = sqrt(dx * dx + dy * dy)
        if (d <= 0f) return FloatArray(0)
        val b = bulge.toDouble()
        // sin(θ/2)=2b/(1+b²)，cos(θ/2)=(1-b²)/(1+b²)（含符号）
        val sinHalf = 2.0 * b / (1.0 + b * b)
        val cosHalf = (1.0 - b * b) / (1.0 + b * b)
        if (kotlin.math.abs(sinHalf) < 1e-9) return FloatArray(0) // 近整圆，半径发散，退化为直线
        val r = d / (2.0 * kotlin.math.abs(sinHalf))
        if (r.isInfinite() || r.isNaN() || r > 1e8f) return FloatArray(0)
        // 弦心距有符号：b>0 圆心在弦左侧（劣弧），b>1 转为优弧侧
        val apothem = (r * cosHalf).toFloat()
        val mx = (x1 + x2) / 2f; val my = (y1 + y2) / 2f
        val nx = -dy / d; val ny = dx / d
        val cx = mx + nx * apothem
        val cy = my + ny * apothem
        val theta = 4.0 * kotlin.math.atan(b)
        val a0 = kotlin.math.atan2((y1 - cy).toDouble(), (x1 - cx).toDouble())
        val n = maxOf(2, (Math.abs(theta) * 12.0).toInt())
        val pts = FloatArray((n - 1) * 2)
        for (i in 1 until n) {
            val a = a0 + theta * i / n
            pts[(i - 1) * 2] = (cx + r * cos(a)).toFloat()
            pts[(i - 1) * 2 + 1] = (cy + r * sin(a)).toFloat()
        }
        return pts
    }

    /**
     * OLE2FRAME/IMAGE/WIPEOUT 占位框（世界坐标 xmin,ymin,xmax,ymax）。
     * OLE2FRAME 用组码 10/20 左上、11/21 右下；IMAGE/WIPEOUT 用插入点 + U/V 矢量张成矩形。
     */
    private fun placeholderBox(rec: EntityRecord, type: String): FloatArray? {
        if (type == "OLE2FRAME") {
            val ax = rec.float(10) ?: return null
            val ay = rec.float(20) ?: return null
            val bx = rec.float(11) ?: return null
            val by = rec.float(21) ?: return null
            return floatArrayOf(minOf(ax, bx), minOf(ay, by), maxOf(ax, bx), maxOf(ay, by))
        }
        val px = rec.float(10) ?: return null
        val py = rec.float(20) ?: return null
        val ux = rec.float(11) ?: return null
        val uy = rec.float(21) ?: return null
        val vx = rec.float(12) ?: return null
        val vy = rec.float(22) ?: return null
        val xs = floatArrayOf(px, px + ux, px + ux + vx, px + vx)
        val ys = floatArrayOf(py, py + uy, py + uy + vy, py + vy)
        var x1 = Float.MAX_VALUE
        var y1 = Float.MAX_VALUE
        var x2 = -Float.MAX_VALUE
        var y2 = -Float.MAX_VALUE
        for (i in 0 until 4) {
            if (xs[i] < x1) x1 = xs[i]
            if (xs[i] > x2) x2 = xs[i]
            if (ys[i] < y1) y1 = ys[i]
            if (ys[i] > y2) y2 = ys[i]
        }
        return floatArrayOf(x1, y1, x2, y2)
    }

    /** ELLIPSE 参数化拍平：中心 + 主轴端点矢量 + 轴比（40）+ 起止参数（41/42，弧度）。 */
    private fun ellipsePoints(
        cx: Float,
        cy: Float,
        mx: Float,
        my: Float,
        ratio: Float,
        t0: Double,
        t1: Double,
    ): FloatArray {
        val a = sqrt(mx * mx + my * my)
        val b = a * ratio
        val theta = atan2(my, mx)
        val ct = cos(theta).toFloat()
        val st = sin(theta).toFloat()
        var end = t1
        if (end <= t0) end += 2.0 * Math.PI
        val n = 40
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val t = t0 + (end - t0) * i / (n - 1)
            val ca = (a * cos(t)).toFloat()
            val sb = (b * sin(t)).toFloat()
            pts[i * 2] = cx + ca * ct - sb * st
            pts[i * 2 + 1] = cy + ca * st + sb * ct
        }
        return pts
    }

    /**
     * 解析 MTEXT 富文本为样式片段：处理 \f 字体（b/i 标志）、\C/\c 颜色、\H 字高、
     * \P 换行、\S 堆叠、\u 转义、{} 作用域；无法识别的控制码丢弃。
     */
    private fun parseMtextRuns(raw: String, baseHeight: Float): List<TextRun> {
        val runs = ArrayList<TextRun>(4)
        val sb = StringBuilder()
        var bold = false
        var italic = false
        var color = 0
        var heightScale = 1f
        // 作用域栈：保存进入 { 前的样式，} 时恢复
        val stack = ArrayList<IntArray>()

        fun flush() {
            if (sb.isNotEmpty()) {
                runs.add(TextRun(sb.toString(), bold, italic, color, heightScale))
                sb.setLength(0)
            }
        }

        fun semi(from: Int): Int {
            val e = raw.indexOf(';', from)
            return if (e < 0) raw.length else e
        }

        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    'P' -> { flush(); sb.append('\n'); i += 2 }
                    'f' -> {
                        flush()
                        val end = semi(i + 2)
                        for (part in raw.substring(i + 2, end).split('|')) {
                            if (part.length >= 2) {
                                if (part[0] == 'b') bold = part[1] == '1'
                                else if (part[0] == 'i') italic = part[1] == '1'
                            }
                        }
                        i = end + 1
                    }
                    'H' -> {
                        flush()
                        val end = semi(i + 2)
                        val v = raw.substring(i + 2, end).toFloatOrNull()
                        if (v != null && v > 0f && baseHeight > 0f) {
                            heightScale = (v / baseHeight).coerceIn(0.2f, 5f)
                        }
                        i = end + 1
                    }
                    'C' -> {
                        flush()
                        val end = semi(i + 2)
                        color = raw.substring(i + 2, end).toIntOrNull() ?: 0
                        i = end + 1
                    }
                    'c' -> {
                        // 真彩色 \c#RRGGBB; 编码为实体色格式
                        flush()
                        val end = semi(i + 2)
                        val rgb = raw.substring(i + 2, end).removePrefix("#").toIntOrNull(16)
                        color = if (rgb != null) encodeTrueColor(rgb) else 0
                        i = end + 1
                    }
                    'S' -> {
                        // 堆叠分数 \S1/2; → 文本 1/2
                        val end = semi(i + 2)
                        sb.append(raw.substring(i + 2, end))
                        i = end + 1
                    }
                    'u' -> {
                        // \u+XXXX; 或 \uXXXX
                        var p = i + 2
                        if (p < raw.length && raw[p] == '+') p++
                        val end = if (p + 4 <= raw.length) p + 4 else raw.length
                        val code = raw.substring(p, end).toIntOrNull(16)
                        if (code != null) sb.append(code.toChar())
                        i = if (end < raw.length && raw[end] == ';') end + 1 else end
                    }
                    '~' -> { sb.append(' '); i += 2 }
                    '{' -> { sb.append('{'); i += 2 }
                    '}' -> { sb.append('}'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    else -> i += 2 // L/O/B/A/W/Q/T/p 等格式控制码：不支持，跳过
                }
            } else if (c == '{') {
                flush()
                stack.add(
                    intArrayOf(
                        if (bold) 1 else 0,
                        if (italic) 1 else 0,
                        color,
                        (heightScale * 1000f).toInt(),
                    ),
                )
                i++
            } else if (c == '}') {
                flush()
                if (stack.isNotEmpty()) {
                    val f = stack.removeAt(stack.size - 1)
                    bold = f[0] == 1
                    italic = f[1] == 1
                    color = f[2]
                    heightScale = f[3] / 1000f
                }
                i++
            } else {
                sb.append(c)
                i++
            }
        }
        flush()
        return runs
    }

    /** TEXT/MTEXT 专有特殊字符：%%c→Ø %%d→° %%p→± %%%→%。 */
    private fun decodePercentCodes(s: String): String = s
        .replace("%%c", "Ø", ignoreCase = true)
        .replace("%%d", "°", ignoreCase = true)
        .replace("%%p", "±", ignoreCase = true)
        .replace("%%%", "%")

    private fun circlePoints(cx: Float, cy: Float, r: Float): FloatArray {
        val n = 40
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = 2.0 * Math.PI * i / n
            pts[i * 2] = cx + (r * cos(a)).toFloat()
            pts[i * 2 + 1] = cy + (r * sin(a)).toFloat()
        }
        return pts
    }

    private fun arcPoints(cx: Float, cy: Float, r: Float, a0: Double, a1: Double): FloatArray {
        var end = a1
        if (end <= a0) end += 2.0 * Math.PI
        val n = 40
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = a0 + (end - a0) * i / (n - 1)
            pts[i * 2] = cx + (r * cos(a)).toFloat()
            pts[i * 2 + 1] = cy + (r * sin(a)).toFloat()
        }
        return pts
    }

    // ---- 词法 ----

    private enum class Section { TABLES, BLOCKS, ENTITIES, OTHER }

    private class EntityRecord(
        val section: Section,
        val type: String,
        val groups: List<Pair<Int, String>>,
    ) {
        private val byCode = groups.toMap()

        fun str(code: Int): String? = byCode[code]
        fun int(code: Int): Int? = byCode[code]?.trim()?.toIntOrNull()
        fun float(code: Int): Float? = byCode[code]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
        fun allFloats(code: Int): List<Float> =
            groups.filter { it.first == code }
                .mapNotNull { it.second.trim().toFloatOrNull()?.takeIf { f -> f.isFinite() } }
    }

    /** 逐对读取 DXF 组码/值，支持回退一对；逐行读取，不缓存整份文件。 */
    private class PairReader(reader: Reader) {
        private val lines = reader.buffered().lineSequence().iterator()
        private var pending: Pair<Int, String>? = null

        fun next(): Pair<Int, String>? {
            pending?.let { pending = null; return it }
            while (lines.hasNext()) {
                val code = lines.next().trim().trimStart('\uFEFF').toIntOrNull() ?: continue
                if (!lines.hasNext()) return null
                return code to lines.next().trim()
            }
            return null
        }

        fun pushBack(pair: Pair<Int, String>) {
            pending = pair
        }
    }

    private fun sectionOf(name: String): Section = when (name) {
        "ENTITIES" -> Section.ENTITIES
        "BLOCKS" -> Section.BLOCKS
        "TABLES" -> Section.TABLES
        else -> Section.OTHER
    }

    /** 流式产出 ENTITIES/BLOCKS/TABLES 段记录，每条记录用完即弃。 */
    private fun forEachRecord(reader: Reader, action: (EntityRecord) -> Unit) {
        val pairs = PairReader(reader)
        var section = Section.OTHER
        while (true) {
            val (code, value) = pairs.next() ?: break
            if (code != 0) continue
            when (value) {
                "SECTION" -> {
                    val p = pairs.next()
                    if (p != null) {
                        if (p.first == 2) section = sectionOf(p.second) else pairs.pushBack(p)
                    }
                }
                "ENDSEC" -> section = Section.OTHER
                "EOF" -> return
                else -> {
                    if (section != Section.ENTITIES && section != Section.BLOCKS && section != Section.TABLES) continue
                    val groups = ArrayList<Pair<Int, String>>()
                    while (true) {
                        val p = pairs.next() ?: break
                        if (p.first == 0) {
                            pairs.pushBack(p)
                            break
                        }
                        groups.add(p)
                    }
                    action(EntityRecord(section, value, groups))
                }
            }
        }
    }

    companion object {
        /**
         * 按文件头 `$DWGCODEPAGE` 与严格 UTF-8 探测字符集；DXF 与 LibreDWG 输出的中间 DXF 共用。
         * 不能一律按 UTF-8 解码，否则 GBK/GB2312 中文 DXF 会变乱码。
         */
        @JvmStatic
        fun detectCharset(file: File): Charset {
            // R2007+ DWG 内部字符串为 UTF-16，LibreDWG 输出 UTF-8，但 $DWGCODEPAGE 可能仍填 ANSI_936；
            // 若整文件是合法 UTF-8 且含非 ASCII，优先按 UTF-8 解码。
            if (isStrictUtf8WithNonAscii(file)) return Charsets.UTF_8
            val head = ByteArray(64 * 1024)
            val n = file.inputStream().use { it.read(head) }
            val text = String(head, 0, maxOf(0, n), Charsets.US_ASCII)
            val m = Regex("\\${'$'}DWGCODEPAGE\\s*\\r?\\n\\s*3\\s*\\r?\\n\\s*([A-Za-z0-9_\\-]+)").find(text)
                ?: return Charsets.UTF_8
            return when (m.groupValues[1].uppercase()) {
                "UTF-8", "UTF8" -> Charsets.UTF_8
                "ANSI_936", "CP936", "GBK" -> Charset.forName("GBK")
                "ANSI_950", "CP950", "BIG5" -> Charset.forName("Big5")
                "ANSI_932", "CP932", "SJIS", "SHIFT_JIS" -> Charset.forName("SJIS")
                "ANSI_949", "CP949", "EUC-KR" -> Charset.forName("EUC-KR")
                "ANSI_1361", "JOHAB" -> Charset.forName("x-Johab")
                "ANSI_874", "TIS-620" -> Charset.forName("TIS-620")
                else -> if (m.groupValues[1].uppercase().startsWith("ANSI_125"))
                    Charset.forName("windows-${m.groupValues[1].substring(5)}")
                else Charsets.UTF_8
            }
        }

        /** 整个文件为严格合法 UTF-8 且至少含一个非 ASCII 字符时返回 true（分块扫描）。 */
        private fun isStrictUtf8WithNonAscii(file: File): Boolean {
            var nonAscii = false
            var pending = 0
            val buf = ByteArray(64 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    var i = 0
                    while (i < n) {
                        val b0 = buf[i].toInt() and 0xFF
                        if (pending > 0) {
                            if (b0 and 0xC0 != 0x80) return false
                            pending--
                            i++
                            continue
                        }
                        if (b0 < 0x80) { i++; continue }
                        nonAscii = true
                        pending = when {
                            b0 and 0xE0 == 0xC0 -> 1
                            b0 and 0xF0 == 0xE0 -> 2
                            b0 and 0xF8 == 0xF0 -> 3
                            else -> return false
                        }
                        i++
                    }
                }
            }
            return nonAscii && pending == 0
        }
    }
}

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
import java.io.InputStream
import java.nio.charset.Charset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * DXF ASCII 解析器：覆盖 ENTITIES 与 BLOCKS 段的公共子集（R12 起）。
 * 只读文本；产出统一的紧凑几何格式。
 * 支持实体：LINE / CIRCLE / ARC / LWPOLYLINE / POLYLINE(+VERTEX) / TEXT / MTEXT /
 * INSERT / ELLIPSE / SPLINE（De Boor 真曲线）/ SOLID / 3DFACE / HATCH / LEADER /
 * MLEADER（引线 + 注释文字）/ DIMENSION（按匿名块展开）/ RAY / XLINE / POINT /
 * ACAD_TABLE（按块引用）/ OLE2FRAME / IMAGE / WIPEOUT（占位框）。
 *
 * 实现：流式两遍扫描。
 *  - 第一遍：HEADER 范围 + TABLES 图层表 + BLOCKS 块定义
 *  - 第二遍：ENTITIES 逐实体构建几何（POLYLINE 顶点在流内合并）
 * 不把整个 DXF 读成 String、也不缓存全部实体记录，避免大图纸 OOM。
 */
class DxfParser private constructor(
    private val openStream: () -> InputStream,
    private val charset: Charset,
) {

    constructor(text: String) : this({ text.byteInputStream(Charsets.UTF_8) }, Charsets.UTF_8)

    constructor(file: File, charset: Charset) : this({ file.inputStream() }, charset)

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
        // HEADER 段在第一遍扫描内顺带解析，不再单独多扫整个文件（大图纸上省一整趟 IO）。
        var ext: BoundingBox? = null

        // 图层表：名字 → ACI 颜色（实体无 62 组码即 ByLayer 时取此色）。
        // LinkedHashMap 保持 TABLES 顺序，并预先注册到 builder，
        // 避免首个实体的实体色被误记为图层色。
        val layerColors = LinkedHashMap<String, Int>()
        val layerLinetypes = HashMap<String, Int>()
        /** 图层冻结/关闭标记：这两类图层不参与绘制（组码 70 bit0、组码 62 负值）。 */
        val layerFrozen = HashMap<String, Boolean>()

        // 第一遍：TABLES 图层/线型/样式 + BLOCKS 块定义（ENTITY 级递归由渲染层展开）
        openStream().use { input ->
            var blockName: String? = null
            var blockBaseX = 0f
            var blockBaseY = 0f
            var blockBuilder: GeometryBuilder? = null
            // R12/AC1006 的模型空间内容写在 BLOCKS 段的 *MODEL_SPACE 块内
            // （ENTITIES 段为空），需并入主几何而非登记为块定义。
            var blockIsModelSpace = false

            // 部分导出器会漏写 ENDBLK，靠下一个 BLOCK 或段尾兜底收尾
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

            forEachRecord(input) { rec ->
                when (rec.section) {
                    Section.HEADER -> if (ext == null) ext = extOf(rec)
                    Section.TABLES -> when (rec.type) {
                        "LAYER" -> {
                            val name = rec.str(2) ?: return@forEachRecord
                            val c = rec.int(62)
                            // 62 为负表示图层关闭，70 的 bit0 表示冻结；两者都不该画出来
                            val frozen = ((rec.int(70) ?: 0) and 1) != 0 || (c != null && c < 0)
                            val color = c?.takeIf { it != 0 }?.let { kotlin.math.abs(it) } ?: 7
                            if (!layerColors.containsKey(name)) layerColors[name] = color
                            layerFrozen[name] = frozen
                            // 图层色必须用 TABLES 的 62，实体色只记录到实体上，避免首个实体色顶替图层色
                            rec.str(6)?.let { layerLinetypes[name] = ltNameToId(it) }
                            // 建表阶段就把冻结状态落进图层表：实体创建图层时只认首次结果
                            builder.layerIndex(name, color, frozen)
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
        for ((name, c) in layerColors) builder.layerIndex(name, c, layerFrozen[name] ?: false)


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
                    for ((ln, c) in layerColors) b.layerIndex(ln, c, layerFrozen[ln] ?: false)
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

        openStream().use { input ->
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
                handleEntity(EntityRecord(rec.section, "POLYLINE", groups, rec.charSet()))
                pendingPolyline = null
                normal.clear()
                control.clear()
            }

            forEachRecord(input) { rec ->
                if (rec.section != Section.ENTITIES) return@forEachRecord
                when (rec.type) {
                    "POLYLINE" -> {
                        flushPolyline()
                        // 记录实例在 forEachRecord 内复用，需深拷贝保留头部组码
                        pendingPolyline = rec.snapshot()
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
        val extBox = ext
        val validExt = extBox != null && isValidExt(extBox)
        // 模型空间含多张并排图框时按图框分页（与 HiCAD 一致，替代布局页签）
        val framePages = FrameSplitter.split(model)
        return DrawingModel(
            geometry = model.geometry,
            layers = model.layers,
            blocks = model.blocks,
            inserts = model.inserts,
            bounds = if (validExt) extBox!! else model.bounds,
            extBounds = if (validExt) extBox else null,
            skippedCount = model.skippedCount,
            stats = model.stats,
            linetypes = model.linetypes,
            layouts = if (framePages.isNotEmpty()) framePages else layouts,
        )
    }

    /** HEADER 段的 $EXTMIN/$EXTMAX（10/20 组码）：变量以 9 组码分隔，逐对推进取值。 */
    private fun extOf(rec: EntityRecord): BoundingBox? {
        var minX = Float.NaN
        var minY = Float.NaN
        var maxX = Float.NaN
        var maxY = Float.NaN
        var variable = ""
        for (i in 0 until rec.count) {
            when (rec.codeAt(i)) {
                9 -> variable = rec.strAt(i)
                10 -> {
                    val v = rec.floatAt(i)
                    if (variable == "\$EXTMIN") minX = v
                    if (variable == "\$EXTMAX") maxX = v
                }
                20 -> {
                    val v = rec.floatAt(i)
                    if (variable == "\$EXTMIN") minY = v
                    if (variable == "\$EXTMAX") maxY = v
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

    /** 解析 HATCH 图案定义时要跳过的噪声组码（见 `parseHatchPattern`）。 */
    private val HATCH_PATTERN_SKIP = intArrayOf(97, 330, 75, 76, 98, 10, 20, 47, 450)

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
        // 组码 8 可能写出空值（"8" + 空行），不能只看是否为 null，
        // 否则实体被挂到 "" 这个不存在的图层上，颜色/线宽全部丢失。
        val layerName = rec.str(8)?.trim()?.takeIf { it.isNotEmpty() } ?: "0"
        // 真彩色（组码 420）优先；否则实体 62；BYBLOCK(0) 必须保留 0 交给
        // BlockExpander 继承 INSERT 色，不能就地落成图层白。
        val color62 = rec.int(62)
        val color = rec.int(420)?.takeIf { it >= 0 }?.let { encodeTrueColor(it) }
            ?: color62?.takeIf { it in 1..255 }
            ?: when {
                color62 == 0 -> 0
                else -> layerColors[layerName] ?: 7
            }
        val width = rec.float(370) ?: 0f
        // 图层色必须用 TABLES 的 62，实体色只记录到实体上，避免首个实体色顶替图层色
        // 冻结状态在建表阶段已写入（见 TABLES/LAYER），此处只认首次结果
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
                val runs = parseMtextRuns(raw, h).map { it.copy(text = decodePercentCodes(it.text)) }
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
                // 真实 B 样条（De Boor 求值）：次数 71、控制点 10/20、节点矢量 40、权重 41（NURBS）；
                // 节点缺失/退化时退化为控制点（或拟合点 11/21）折线
                val cx = rec.allFloats(10)
                val cy = rec.allFloats(20)
                val fx = rec.allFloats(11)
                val fy = rec.allFloats(21)
                val pts = splinePoints(
                    rec.int(71) ?: 0, cx, cy,
                    rec.allFloats(40), rec.allFloats(41),
                ) ?: fallbackSplinePolygon(cx, cy, fx, fy)
                if (pts == null) return false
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
            "MLEADER", "MULTILEADER" -> parseMleader(rec, b, layer, color, width, ::o)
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
        // 跳过环后可能出现的噪声组码：引用计数、句柄、样式/类型、
        // 种子点（98/10/20）、像素尺寸（47）、solid/group（450）。
        // 不同导出器把种子点放在图案定义之前或之后，两种顺序都要能吃下。
        while (i < groups.size && groups[i].first in HATCH_PATTERN_SKIP) i++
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
        // 每弧度 24 段（约 1/4 圆弧 38 段），上限 96：椅子/桌角这类小圆弧放大后不再见折角
        val n = maxOf(4, minOf(96, (Math.abs(theta) * 24.0).toInt()))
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
        // 采样密度跟随张角：整圆 64 段，小弧段自动降段数；上限 96 防止畸形参数拖垮内存
        val n = ((end - t0) / (2.0 * Math.PI) * 64.0).toInt().coerceIn(8, 96)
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

    /**
     * TEXT/MTEXT 专有特殊字符：%%c→Ø %%d→° %%p→± %%%→%。
     * %%u/%%o 是下划线/上划线的开关，本身不占位，直接剔除（否则会原样画在图上）。
     */
    private fun decodePercentCodes(s: String): String = s
        .replace("%%c", "Ø", ignoreCase = true)
        .replace("%%d", "°", ignoreCase = true)
        .replace("%%p", "±", ignoreCase = true)
        .replace("%%u", "", ignoreCase = true)
        .replace("%%o", "", ignoreCase = true)
        .replace("%%%", "%")

    private fun circlePoints(cx: Float, cy: Float, r: Float): FloatArray {
        // 64 段：放大 20 倍看仍然看不出多边形的边（40 段在这个倍率下能数出棱角）
        val n = 64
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
        // 按张角分档：小圆弧不再固定 40 点（省内存），大圆弧给到 96 点保圆顺
        val n = ((end - a0) / (2.0 * Math.PI) * 64.0).toInt().coerceIn(8, 96)
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = a0 + (end - a0) * i / (n - 1)
            pts[i * 2] = cx + (r * cos(a)).toFloat()
            pts[i * 2 + 1] = cy + (r * sin(a)).toFloat()
        }
        return pts
    }

    /**
     * B 样条 De Boor 求值：按节点矢量在每个节点区间均匀采样。
     * 权重齐全且全正时按 NURBS 齐次坐标求值。
     * 次数/节点不满足 n≥d+1 且 knots.size≥n+d+1，或参数区间退化时返回 null。
     */
    private fun splinePoints(
        degree: Int,
        xs: List<Float>,
        ys: List<Float>,
        knots: List<Float>,
        weights: List<Float>,
    ): FloatArray? {
        val n = minOf(xs.size, ys.size)
        if (n < 2) return null
        val d = degree.coerceIn(1, n - 1)
        if (n < d + 1 || knots.size < n + d + 1) return null
        val t0 = knots[d]
        val t1 = knots[n]
        if (t1 <= t0) return null
        val rational = weights.size == n && weights.all { it > 0f }
        val steps = ((n - d) * 12).coerceIn(24, 720)
        val out = FloatArray((steps + 1) * 2)
        for (s in 0..steps) {
            val t = t0 + (t1 - t0) * s / steps
            val p = deBoor(t, d, n, xs, ys, knots, if (rational) weights else null)
            out[s * 2] = p[0]
            out[s * 2 + 1] = p[1]
        }
        return out
    }

    /** De Boor 递推：span k 满足 knots[k] ≤ t < knots[k+1]，控制点窗口 [k-d, k]。 */
    private fun deBoor(
        t: Float,
        d: Int,
        n: Int,
        xs: List<Float>,
        ys: List<Float>,
        knots: List<Float>,
        weights: List<Float>?,
    ): FloatArray {
        var k = d
        while (k < n - 1 && knots[k + 1] <= t) k++
        val px = FloatArray(d + 1)
        val py = FloatArray(d + 1)
        val pw = FloatArray(d + 1)
        for (i in 0..d) {
            val j = k - d + i
            px[i] = xs[j] * (weights?.get(j) ?: 1f)
            py[i] = ys[j] * (weights?.get(j) ?: 1f)
            pw[i] = weights?.get(j) ?: 1f
        }
        for (lvl in 1..d) {
            for (i in d downTo lvl) {
                val j = k - d + i
                val den = knots[j + d - lvl + 1] - knots[j]
                val alpha = if (den > 1e-9f || den < -1e-9f) {
                    ((t - knots[j]) / den).coerceIn(0f, 1f)
                } else {
                    0f
                }
                px[i] = (1 - alpha) * px[i - 1] + alpha * px[i]
                py[i] = (1 - alpha) * py[i - 1] + alpha * py[i]
                pw[i] = (1 - alpha) * pw[i - 1] + alpha * pw[i]
            }
        }
        return if (weights != null && pw[d] > 1e-9f) {
            floatArrayOf(px[d] / pw[d], py[d] / pw[d])
        } else {
            floatArrayOf(px[d], py[d])
        }
    }

    /** 样条退化兜底：控制点优先，其次拟合点（组码 11/21）。 */
    private fun fallbackSplinePolygon(
        cx: List<Float>,
        cy: List<Float>,
        fx: List<Float>,
        fy: List<Float>,
    ): FloatArray? {
        val useFit = cx.size < 2
        val xs = if (useFit) fx else cx
        val ys = if (useFit) fy else cy
        val n = minOf(xs.size, ys.size)
        if (n < 2) return null
        val pts = FloatArray(n * 2)
        for (k in 0 until n) {
            pts[k * 2] = xs[k]
            pts[k * 2 + 1] = ys[k]
        }
        return pts
    }

    /**
     * MLEADER 多重引线：按 CONTEXT_DATA 结构做状态机解析。
     * 300 开启上下文；302 "LEADER{" 开启引线节点（10/20 末点 + 11/21/40 狗腿）；
     * 304 "LEADER_LINE{" 开启引线折线（10/20 顶点序列），305 "}" 收束一条线；
     * 304 文本 + 12/22 位置 + 41 字高 + 42 弧度旋转为注释内容。
     */
    private fun parseMleader(
        rec: EntityRecord,
        b: GeometryBuilder,
        layer: Int,
        color: Int,
        width: Float,
        o: (FloatArray) -> FloatArray,
    ): Boolean {
        var inContext = false
        var inLeader = false
        var inLine = false
        val text = StringBuilder()
        var textX = 0f; var textY = 0f; var hasTextPos = false
        var textHeight = 0f
        var textRotation = 0f
        var lastX = 0f; var lastY = 0f; var hasLast = false
        var dogX = 0f; var dogY = 0f; var dogLen = 0f
        var linePts = ArrayList<FloatArray>()
        var drawn = 0

        fun finishLine() {
            if (linePts.size >= 2) {
                val pts = FloatArray(linePts.size * 2)
                for (k in linePts.indices) {
                    pts[k * 2] = linePts[k][0]
                    pts[k * 2 + 1] = linePts[k][1]
                }
                b.addGeometry(EntityType.LWPOLYLINE, layer, color, width, o(pts))
                addLeaderArrow(b, layer, color, linePts, o)
                drawn++
            }
            linePts = ArrayList()
        }

        for ((c, v) in rec.groups) {
            val f = v.trim().toFloatOrNull()
            when (c) {
                300 -> inContext = v.contains("CONTEXT_DATA{")
                301 -> if (v == "}") inContext = false
                302 -> if (v == "LEADER{") {
                    inLeader = true
                    inLine = false
                }
                303 -> if (v == "}") {
                    // 引线节点结束：狗腿（基线）从末点沿狗腿向量延伸 dogleg_length
                    if (hasLast && (dogX != 0f || dogY != 0f)) {
                        val len = sqrt(dogX * dogX + dogY * dogY)
                        if (len > 1e-9f) {
                            val ext = if (dogLen > 1e-4f) dogLen else len
                            b.addGeometry(
                                EntityType.LINE, layer, color, width,
                                o(floatArrayOf(lastX, lastY, lastX + dogX / len * ext, lastY + dogY / len * ext)),
                            )
                            drawn++
                        }
                    }
                    inLeader = false
                    hasLast = false
                    dogX = 0f; dogY = 0f; dogLen = 0f
                }
                304 -> when {
                    v == "LEADER_LINE{" -> {
                        inLine = true
                        linePts = ArrayList()
                    }
                    inContext && !inLeader && v != "}" -> text.append(v)
                }
                305 -> if (v == "}") {
                    finishLine()
                    inLine = false
                }
                10 -> when {
                    inLine -> linePts.add(floatArrayOf(f ?: 0f, 0f))
                    inLeader && !inLine -> { lastX = f ?: 0f; hasLast = true }
                }
                20 -> when {
                    inLine -> if (linePts.isNotEmpty()) linePts[linePts.size - 1][1] = f ?: 0f
                    inLeader && !inLine -> lastY = f ?: 0f
                }
                11 -> if (inLeader && !inLine) dogX = f ?: 0f
                21 -> if (inLeader && !inLine) dogY = f ?: 0f
                40 -> if (inLeader && !inLine) dogLen = f ?: 0f
                12 -> if (inContext && !inLeader && !hasTextPos) textX = f ?: 0f
                22 -> if (inContext && !inLeader && !hasTextPos) { textY = f ?: 0f; hasTextPos = true }
                41 -> if (inContext && !inLeader && textHeight == 0f) textHeight = f ?: 0f
                42 -> if (inContext && !inLeader) textRotation = f ?: 0f
            }
        }
        finishLine()

        val content = text.toString()
        if (content.isNotEmpty() && hasTextPos && textHeight > 0f) {
            val p = o(floatArrayOf(textX, textY))
            val rot = Math.toDegrees(textRotation.toDouble()).toFloat()
            val runs = parseMtextRuns(content, textHeight).map { it.copy(text = decodePercentCodes(it.text)) }
            b.addText(
                EntityType.MTEXT, layer, color, runs.joinToString("") { it.text },
                p[0], p[1], textHeight, rot, 1, 1f,
            )
            drawn++
        }
        return drawn > 0
    }

    // ---- 词法 ----

    private enum class Section { TABLES, BLOCKS, ENTITIES, HEADER, OTHER }

/**
     * DXF 记录：组码与取值扁平存放在「IntArray 码 + 字节池」中。
     * 数值按字节就地解析（[float]/[int]/[allFloats] 不产生 String），
     * 只有真正需要文本的字段（图层名、文字、块名）才解码——大图纸解析的主要性能来源。
     * [groups] 提供旧式 Pair 视图，供 HATCH 等按下标顺序扫描的解析复用。
     */
    private class EntityRecord(
        var section: Section,
        var type: String,
        private val charset: Charset,
    ) {
        var count = 0
            private set
        var codes = IntArray(16)
            private set
        private var starts = IntArray(16)
        private var lens = IntArray(16)
        private var pool = ByteArray(128)
        private var poolLen = 0

        constructor(section: Section, type: String, groups: List<Pair<Int, String>>, charset: Charset) :
            this(section, type, charset) {
            for (g in groups) add(g.first, g.second)
        }

        fun reset() {
            count = 0
            poolLen = 0
        }

        fun add(code: Int, src: ByteArray, off: Int, len: Int) {
            if (count == codes.size) {
                val cap = count * 2
                codes = codes.copyOf(cap)
                starts = starts.copyOf(cap)
                lens = lens.copyOf(cap)
            }
            if (poolLen + len > pool.size) {
                var cap = pool.size * 2
                while (cap < poolLen + len) cap *= 2
                pool = pool.copyOf(cap)
            }
            System.arraycopy(src, off, pool, poolLen, len)
            codes[count] = code
            starts[count] = poolLen
            lens[count] = len
            poolLen += len
            count++
        }

        fun add(code: Int, value: String) {
            val bytes = value.toByteArray(charset)
            add(code, bytes, 0, bytes.size)
        }

        /** 深拷贝一条记录（POLYLINE 头部需跨记录保留）。 */
        fun snapshot(): EntityRecord {
            val copy = EntityRecord(section, type, charset)
            copy.codes = codes.copyOf(maxOf(1, count))
            copy.starts = starts.copyOf(maxOf(1, count))
            copy.lens = lens.copyOf(maxOf(1, count))
            copy.pool = pool.copyOf(maxOf(1, poolLen))
            copy.poolLen = poolLen
            copy.count = count
            return copy
        }

        fun strAt(i: Int): String = String(pool, starts[i], lens[i], charset)
        fun floatAt(i: Int): Float {
            val d = Lex.parseDoubleBytes(pool, starts[i], lens[i])
            return if (d.isNaN()) 0f else d.toFloat()
        }
        fun intAt(i: Int): Int? = Lex.parseIntBytes(pool, starts[i], lens[i])
        fun codeAt(i: Int): Int = codes[i]

        private fun indexOf(code: Int): Int {
            var i = count - 1
            while (i >= 0) {
                if (codes[i] == code) return i
                i--
            }
            return -1
        }

        fun str(code: Int): String? {
            val i = indexOf(code)
            return if (i < 0) null else strAt(i)
        }

        fun int(code: Int): Int? {
            val i = indexOf(code)
            return if (i < 0) null else intAt(i)
        }

        fun float(code: Int): Float? {
            val i = indexOf(code)
            if (i < 0) return null
            val d = Lex.parseDoubleBytes(pool, starts[i], lens[i])
            if (d.isNaN() || !d.isFinite()) return null
            return d.toFloat()
        }

        fun allFloats(code: Int): List<Float> {
            var out: ArrayList<Float>? = null
            for (i in 0 until count) {
                if (codes[i] != code) continue
                val d = Lex.parseDoubleBytes(pool, starts[i], lens[i])
                if (d.isNaN() || !d.isFinite()) continue
                if (out == null) out = ArrayList(4)
                out.add(d.toFloat())
            }
            return out ?: emptyList()
        }

        /** 旧式 (组码, 文本) 视图：仅在下标顺序扫描的解析中使用，按需解码。 */
        val groups: List<Pair<Int, String>>
            get() = object : AbstractList<Pair<Int, String>>() {
                override val size: Int get() = count
                override fun get(index: Int): Pair<Int, String> = codes[index] to strAt(index)
            }

        fun charSet(): Charset = charset
    }

    /**
     * 组码扫描器：字节级读取，按行切片，不把整份文件读入内存，也不为每行造 String。
     * [nextPair] 后 [valueOffset]/[valueLength] 指向内部行缓冲，仅在下一次读取前有效。
     */
    private class GroupScanner(private val input: InputStream) {
        private var buf = ByteArray(1 shl 20)
        private var bufLen = 0
        private var pos = 0
        private var eof = false
        private var line = ByteArray(1 shl 10)
        private var lineLen = 0

        var code = 0
            private set
        private var vStart = 0
        private var vLen = 0
        private var pending = false
        private var pbCode = 0
        private var pbValue = ByteArray(0)
        private var pbLen = 0

        fun valueOffset(): Int = vStart
        fun valueLength(): Int = vLen
        fun valueBuffer(): ByteArray = line

        private fun ensure(): Boolean {
            if (pos < bufLen) return true
            while (true) {
                if (eof) return false
                bufLen = input.read(buf)
                pos = 0
                if (bufLen <= 0) {
                    eof = true
                    return false
                }
                return true
            }
        }

        /** 读一行（不含 CR/LF）到 line，返回是否读到内容。 */
        private fun readLine(): Boolean {
            lineLen = 0
            var saw = false
            while (true) {
                if (!ensure()) return saw
                saw = true
                var i = pos
                while (i < bufLen) {
                    val c = buf[i].toInt()
                    if (c == 0x0A) {
                        val n = i - pos
                        append(pos, n)
                        pos = i + 1
                        return true
                    }
                    i++
                }
                append(pos, bufLen - pos)
                pos = bufLen
            }
        }

        private fun append(from: Int, n: Int) {
            if (n <= 0) return
            if (lineLen + n > line.size) {
                var cap = line.size * 2
                while (cap < lineLen + n) cap *= 2
                line = line.copyOf(cap)
            }
            System.arraycopy(buf, from, line, lineLen, n)
            lineLen += n
        }

        fun nextPair(): Boolean {
            if (pending) {
                pending = false
                code = pbCode
                if (pbLen > line.size) line = ByteArray(pbLen)
                System.arraycopy(pbValue, 0, line, 0, pbLen)
                vStart = 0
                vLen = pbLen
                return true
            }
            while (true) {
                if (!readLine()) return false
                val start = Lex.skipWs(line, 0, lineLen)
                val end = Lex.trimEnd(line, start, lineLen)
                if (start >= end) continue // 空行
                val c = Lex.codeOf(line, start, end - start)
                if (c == Int.MIN_VALUE) continue // 非法组码行
                // 值行：允许为空（DXF 里空值等价空串）
                if (!readLine()) return false
                code = c
                vStart = Lex.skipWs(line, 0, lineLen)
                vLen = Lex.trimEnd(line, vStart, lineLen) - vStart
                return true
            }
        }

        fun pushBack() {
            if (pbValue.size < vLen) pbValue = ByteArray(vLen)
            System.arraycopy(line, vStart, pbValue, 0, vLen)
            pbLen = vLen
            pbCode = code
            pending = true
        }

        fun valueString(): String = String(line, vStart, vLen, Charsets.UTF_8)

        fun close() {
            runCatching { input.close() }
        }
    }

    private fun sectionOf(name: String): Section = when (name) {
        "HEADER" -> Section.HEADER
        "ENTITIES" -> Section.ENTITIES
        "BLOCKS" -> Section.BLOCKS
        "TABLES" -> Section.TABLES
        else -> Section.OTHER
    }

    /** 流式产出 TABLES/BLOCKS/ENTITIES 段记录，每条记录复用同一实例，用完即弃。 */
    private fun forEachRecord(input: InputStream, action: (EntityRecord) -> Unit) {
        val scanner = GroupScanner(input)
        val rec = EntityRecord(Section.OTHER, "", charset)
        var section = Section.OTHER
        var collecting = false
        while (true) {
            if (!scanner.nextPair()) break
            val code = scanner.code
            if (!collecting) {
                if (code != 0) continue
                val token = scanner.valueString()
                when (token) {
                    "SECTION" -> {
                        if (scanner.nextPair()) {
                            if (scanner.code == 2) {
                                section = sectionOf(scanner.valueString())
                                // HEADER 段没有实体 0 组码，段名后立刻开始收集，
                                // 否则 $EXTMIN/$EXTMAX 等变量会被整段丢弃
                                rec.section = section
                                rec.type = ""
                                rec.reset()
                                collecting = section == Section.HEADER
                            } else {
                                scanner.pushBack()
                            }
                        }
                    }
                    "ENDSEC" -> section = Section.OTHER
                    "EOF" -> break
                    else -> {
                        if (section == Section.OTHER) continue
                        rec.section = section
                        rec.type = token
                        rec.reset()
                        collecting = true
                    }
                }
                continue
            }
            // 收集当前实体的全部组码，遇到下一个 0 组码则回到头部处理
            if (code == 0) {
                scanner.pushBack()
                action(rec)
                collecting = false
                continue
            }
            rec.add(code, scanner.valueBuffer(), scanner.valueOffset(), scanner.valueLength())
        }
        scanner.close()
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
                else -> {
                    // 只认完整编码名：ANSI_125 这类残缺值会得到 "windows-"，
                    // Charset.forName 会抛 IllegalCharsetNameException，畸形文件不该拖垮整张图。
                    val code = m.groupValues[1].uppercase()
                    val suffix = code.removePrefix("ANSI_")
                    val name = if (
                        code.startsWith("ANSI_125") &&
                        suffix.length == 4 &&
                        suffix.all { it in '0'..'9' }
                    ) {
                        "windows-$suffix"
                    } else {
                        null
                    }
                    if (name != null && Charset.isSupported(name)) Charset.forName(name) else Charsets.UTF_8
                }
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

/** DXF 词法小工具：字节级数值解析，供解析主类与嵌套记录类共用。 */
private object Lex {
    fun codeOf(b: ByteArray, off: Int, len: Int): Int {
        var i = skipWs(b, off, off + len)
        val end = off + len
        var neg = false
        if (i < end) {
            val c = b[i].toInt()
            if (c == 0x2D) { neg = true; i++ } else if (c == 0x2B) i++
        }
        var v = 0
        var digits = 0
        while (i < end) {
            val c = b[i].toInt() - 0x30
            if (c < 0 || c > 9) break
            v = v * 10 + c
            digits++
            i++
        }
        return if (digits == 0) Int.MIN_VALUE else if (neg) -v else v
    }

    fun skipWs(b: ByteArray, i0: Int, end: Int): Int {
        var i = i0
        while (i < end) {
            val c = b[i].toInt() and 0xFF
            // 0xEFBBBF 为 UTF-8 BOM，部分导出器写在文件首行
            if (c == 0x20 || c == 0x09 || c == 0x0D || c == 0x0A || c == 0xEF || c == 0xBB || c == 0xBF) i++ else break
        }
        return i
    }

    fun trimEnd(b: ByteArray, start: Int, end0: Int): Int {
        var end = end0
        while (end > start) {
            val c = b[end - 1].toInt() and 0xFF
            if (c == 0x20 || c == 0x09 || c == 0x0D || c == 0x0A) end-- else break
        }
        return end
    }

    /** 字节区间直接解析 double；非法返回 NaN。整数、小数、指数形式均支持。 */
    fun parseDoubleBytes(b: ByteArray, off: Int, len: Int): Double {
        var i = skipWs(b, off, off + len)
        val end = trimEnd(b, i, off + len)
        if (i >= end) return Double.NaN
        var neg = false
        val c0 = b[i].toInt()
        if (c0 == 0x2D) { neg = true; i++ } else if (c0 == 0x2B) i++
        var mantissa = 0.0
        var digits = 0
        while (i < end) {
            val d = b[i].toInt() - 0x30
            if (d < 0 || d > 9) break
            mantissa = mantissa * 10.0 + d
            digits++
            i++
        }
        var exp = 0
        if (i < end && b[i].toInt() == 0x2E) {
            i++
            while (i < end) {
                val d = b[i].toInt() - 0x30
                if (d < 0 || d > 9) break
                mantissa = mantissa * 10.0 + d
                exp--
                digits++
                i++
            }
        }
        if (digits == 0) return Double.NaN
        if (i < end) {
            val e = b[i].toInt() and 0xFF
            if (e == 0x65 || e == 0x45) {
                i++
                var eneg = false
                if (i < end) {
                    val s = b[i].toInt()
                    if (s == 0x2D) { eneg = true; i++ } else if (s == 0x2B) i++
                }
                var ev = 0
                while (i < end) {
                    val d = b[i].toInt() - 0x30
                    if (d < 0 || d > 9) break
                    ev = ev * 10 + d
                    i++
                }
                exp += if (eneg) -ev else ev
            }
        }
        val v = if (exp == 0) mantissa else mantissa * Math.pow(10.0, exp.toDouble())
        return if (neg) -v else v
    }

    fun parseIntBytes(b: ByteArray, off: Int, len: Int): Int? {
        val v = codeOf(b, off, len)
        return if (v == Int.MIN_VALUE) null else v
    }


}

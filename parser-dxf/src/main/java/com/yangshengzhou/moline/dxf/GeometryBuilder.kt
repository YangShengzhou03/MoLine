package com.yangshengzhou.moline.dxf

import com.yangshengzhou.moline.core.Attrib
import com.yangshengzhou.moline.core.BlockDefinition
import com.yangshengzhou.moline.core.BoundingBox
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.EntityType
import com.yangshengzhou.moline.core.GeometryModel
import com.yangshengzhou.moline.core.HatchLoops
import com.yangshengzhou.moline.core.HatchPattern
import com.yangshengzhou.moline.core.InsertRecord
import com.yangshengzhou.moline.core.TextRun
import com.yangshengzhou.moline.core.Layer
import com.yangshengzhou.moline.core.ParseStats
import com.yangshengzhou.moline.core.TextEntity
import java.util.HashMap

/**
 * 紧凑几何布局构建器：parser-dxf 与 parser-dwg 共用，保证产物一致。
 * 采用两段式：先按实体追加到动态缓冲，最后一次性冻结为平行数组。
 */
class GeometryBuilder(capacityHint: Int = 1 shl 12) {
    // 初始容量按预期实体数给出：块定义通常只有个位数实体，若沿用主图的 4096/65536 预分配，
    // 上千个块会累计申请数百 MB 短命数组，GC 压力远超实体构建本身。
    private val vertexBuf = ArrayList<Float>(capacityHint * 4)
    private val typeList = ArrayList<Int>(capacityHint)
    private val offsetList = ArrayList<Int>(capacityHint)
    private val countList = ArrayList<Int>(capacityHint)
    private val layerList = ArrayList<Int>(capacityHint)
    private val colorList = ArrayList<Int>(capacityHint)
    private val widthList = ArrayList<Float>(capacityHint)
    private val ltList = ArrayList<Int>(capacityHint)
    private val textList = ArrayList<TextEntity>(capacityHint)
    private val hatchList = ArrayList<HatchLoops>()
    private val layerNames = ArrayList<String>()
    private val layerColors = ArrayList<Int>()
    private val layerFrozen = ArrayList<Boolean>()
    private val layerIndexMap = HashMap<String, Int>()
    private var minX = Float.MAX_VALUE
    private var minY = Float.MAX_VALUE
    private var maxX = -Float.MAX_VALUE
    private var maxY = -Float.MAX_VALUE

    fun layerIndex(name: String, colorIndex: Int, frozen: Boolean): Int {
        layerIndexMap[name]?.let { return it }
        val idx = layerNames.size
        layerNames.add(name)
        layerColors.add(colorIndex)
        layerFrozen.add(frozen)
        layerIndexMap[name] = idx
        return idx
    }

    /** 追加一个几何实体；points 为扁平 x,y 数组。INSERT 占位实体传 inBounds=false 以免污染 fit 边界。 */
    fun addGeometry(
        type: EntityType,
        layer: Int,
        color: Int,
        width: Float,
        points: FloatArray,
        inBounds: Boolean = true,
        linetype: Int = 0,
    ) {
        if (points.size < 4 || points.size % 2 != 0) return
        // 损坏 DXF 可能给出 NaN/Infinity，进入 RTree/Canvas 后会污染包围盒甚至崩溃；统一兜底为 0
        var hasBad = false
        for (v in points) if (!v.isFinite()) { hasBad = true; break }
        val safe = if (hasBad) FloatArray(points.size) { if (points[it].isFinite()) points[it] else 0f } else points
        val safeWidth = if (width.isFinite() && width >= 0f) width else 0f
        val offset = vertexBuf.size
        for (v in safe) vertexBuf.add(v)
        typeList.add(type.code)
        offsetList.add(offset)
        countList.add(safe.size / 2)
        layerList.add(layer)
        colorList.add(color)
        widthList.add(safeWidth)
        ltList.add(linetype)
        if (inBounds) updateBounds(safe)
    }

    /** 追加一条文字（TEXT/MTEXT 解析后调用）；FIT 拉伸文字的插入点即两点中点。 */
    fun addText(
        type: EntityType,
        layer: Int,
        color: Int,
        content: String,
        x: Float,
        y: Float,
        height: Float,
        rotation: Float,
        align: Int,
        widthFactor: Float,
        verticalAlign: Int = 0,
        fitWidth: Float = 0f,
        obliqueSkew: Float = 0f,
        fontHint: Int = 0,
        fontFile: String = "",
        bigFontFile: String = "",
        runs: List<TextRun> = emptyList(),
    ) {
        // 文字实体在几何模型中占位（offset 指向当前顶点末尾，count=0）
        val entityIndex = typeList.size
        // 文字不占顶点，占一个空几何位以保持平行数组对齐
        typeList.add(type.code)
        offsetList.add(vertexBuf.size)
        countList.add(0)
        layerList.add(layer)
        colorList.add(color)
        widthList.add(0f)
        ltList.add(0)
        textList.add(
            TextEntity(
                entityIndex, layer, content,
                if (x.isFinite()) x else 0f,
                if (y.isFinite()) y else 0f,
                if (height.isFinite() && height > 0f) height else 0f,
                if (rotation.isFinite()) rotation else 0f,
                align, color,
                if (widthFactor.isFinite() && widthFactor > 0f) widthFactor else 1f,
                verticalAlign,
                if (fitWidth.isFinite() && fitWidth > 0f) fitWidth else 0f,
                if (obliqueSkew.isFinite()) obliqueSkew else 0f,
                fontHint, fontFile, bigFontFile, runs,
            ),
        )
    }

    /** 登记 HATCH 填充环：entityIndex 为已追加的 HATCH 实体号，loops 含外环与全部孔洞。 */
    fun addHatch(
        entityIndex: Int,
        loops: List<FloatArray>,
        solidFill: Boolean,
        pattern: HatchPattern?,
    ) {
        if (loops.isEmpty()) return
        hatchList.add(HatchLoops(entityIndex, loops, solidFill, pattern))
    }

    /** 把 [from] 起追加的全部实体设为同一线型（HATCH 轮廓等单实体展开多条几何时使用）。 */
    fun setEntityLinetype(from: Int, linetype: Int) {
        for (i in from until ltList.size) ltList[i] = linetype
    }

    fun setInsertInfo(
        entityIndex: Int,
        blockName: String,
        x: Float,
        y: Float,
        scaleX: Float,
        scaleY: Float,
        rotation: Float,
        rows: Int = 1,
        cols: Int = 1,
        rowSpacing: Float = 0f,
        colSpacing: Float = 0f,
    ) {
        insertBlocks.add(InsertRecord(entityIndex, blockName, x, y, scaleX, scaleY, rotation, rows, cols, rowSpacing, colSpacing))
    }

    /** 为指定 INSERT 实体追加一个块属性（ATTRIB）。 */
    fun addAttrib(insertIndex: Int, attrib: Attrib) {
        attribMap.getOrPut(insertIndex) { ArrayList() }.add(attrib)
    }

    /** 当前实体累计边界快照（冻结前可用，供 RAY/XLINE 裁剪等后处理）。 */
    fun boundsSnapshot(): BoundingBox =
        if (minX > maxX) BoundingBox(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        else BoundingBox(minX, minY, maxX, maxY)

    /** INSERT 实体索引 → 属性列表（ATTRIB 实例），构建时并入对应 [InsertRecord]。 */
    private val attribMap = HashMap<Int, MutableList<Attrib>>()

    /** INSERT 实体的块引用表：渲染前由 BlockExpander 展开。 */
    val insertBlocks: MutableList<InsertRecord> = ArrayList()

    val entityCount: Int get() = typeList.size

    private fun updateBounds(points: FloatArray) {
        var i = 0
        while (i < points.size) {
            val x = points[i]; val y = points[i + 1]
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            i += 2
        }
    }

    fun buildWithSkipped(
        blocks: Map<String, BlockDefinition>,
        durationMs: Long,
        skippedCount: Int,
        linetypes: List<FloatArray> = emptyList(),
    ): DrawingModel {
        val layers = layerNames.indices.map { Layer(it, layerNames[it], layerColors[it], layerFrozen[it]) }
        val geometry = freezeGeometry()
        val bounds = if (minX > maxX) BoundingBox(0f, 0f, 1f, 1f) else BoundingBox(minX, minY, maxX, maxY)
        val inserts = insertBlocks.map { it.copy(attribs = attribMap[it.entityIndex] ?: emptyList()) }
        return DrawingModel(geometry, layers, blocks, inserts, bounds, null, skippedCount, ParseStats("DXF", durationMs, geometry.entityCount, skippedCount), linetypes)
    }

    /** 供块定义内部复用：冻结动态缓冲为独立的紧凑几何模型（不含 INSERT 记录）。 */
    fun buildGeometryOnly(): GeometryModel = freezeGeometry()

    /** 块定义专用：除几何外携带块内 INSERT 记录，供 BlockExpander 递归展开嵌套块。 */
    fun buildBlockModel(): GeometryModel = freezeGeometry(inserts = insertBlocks.toList())

    private fun freezeGeometry(inserts: List<InsertRecord> = emptyList()): GeometryModel = GeometryModel(
        vertices = vertexBuf.toFloatArray(),
        entityTypes = typeList.toIntArray(),
        entityOffsets = offsetList.toIntArray(),
        entityCounts = countList.toIntArray(),
        layerIds = layerList.toIntArray(),
        colorIndices = colorList.toIntArray(),
        lineWidths = widthList.toFloatArray(),
        textEntities = textList,
        linetypeIds = ltList.toIntArray(),
        inserts = inserts,
        hatchLoops = hatchList,
    )
}

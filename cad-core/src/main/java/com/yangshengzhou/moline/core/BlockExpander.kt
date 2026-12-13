package com.yangshengzhou.moline.core

import java.util.HashMap
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 把 DrawingModel 中的 INSERT 记录展开成实际几何，供渲染使用。
 *
 * 只展开顶层 INSERT；块中嵌套的 INSERT 暂不递归（P0 范围）。
 * 展开后的实体继承 INSERT 的图层；颜色保留块内实体自身的 ACI 色，
 * BYBLOCK(0) 的实体继承 INSERT 的颜色。
 */
object BlockExpander {
    fun expand(model: DrawingModel): DrawingModel {
        if (model.inserts.isEmpty() && model.layouts.all { it.inserts.isEmpty() }) return model

        val ms = expandSpace(model.geometry, model.inserts, model.blocks, model.skippedCount)
        val layouts = model.layouts.map { layout ->
            val res = expandSpace(layout.geometry, layout.inserts, model.blocks, 0)
            val bounds = computeBounds(res.geometry.vertices).takeIf { !it.isEmpty } ?: layout.bounds
            LayoutPage(layout.name, res.geometry, emptyList(), bounds)
        }

        val bounds = model.extBounds ?: computeBounds(ms.geometry.vertices)
        return DrawingModel(
            geometry = ms.geometry,
            layers = model.layers,
            blocks = model.blocks,
            inserts = emptyList(),
            bounds = bounds,
            extBounds = model.extBounds,
            skippedCount = ms.skipped,
            stats = model.stats,
            linetypes = model.linetypes,
            layouts = layouts,
        )
    }

    /** 展开单个空间（模型空间或布局）的 INSERT 记录；texts 随展开同步迁移。 */
    private class ExpandResult(val geometry: GeometryModel, val skipped: Int)

    private fun expandSpace(
        g: GeometryModel,
        inserts: List<InsertRecord>,
        blocks: Map<String, BlockDefinition>,
        skippedStart: Int,
    ): ExpandResult {
        val verts = ArrayList<Float>(g.vertices.size)
        val types = ArrayList<Int>(g.entityTypes.size)
        val offsets = ArrayList<Int>(g.entityOffsets.size)
        val counts = ArrayList<Int>(g.entityCounts.size)
        val layerIds = ArrayList<Int>(g.layerIds.size)
        val colors = ArrayList<Int>(g.colorIndices.size)
        val widths = ArrayList<Float>(g.lineWidths.size)
        val lts = ArrayList<Int>(if (g.linetypeIds.size == g.entityCount) g.entityCount else 0)
        val texts = ArrayList<TextEntity>(g.textEntities.size)
        var skipped = skippedStart

        // 预建索引：INSERT 与文字按实体号 O(1) 命中，避免双重线性扫描。
        val insertMap = HashMap<Int, InsertRecord>(inserts.size)
        for (ins in inserts) insertMap[ins.entityIndex] = ins
        val textMap = HashMap<Int, MutableList<TextEntity>>()
        for (t in g.textEntities) {
            textMap.getOrPut(t.entityIndex) { ArrayList(2) }.add(t)
        }

        for (e in 0 until g.entityCount) {
            val insert = insertMap[e]
            if (insert == null) {
                appendEntity(g, e, 0f, 0f, 1f, 1f, 0f, verts, types, offsets, counts, layerIds, colors, widths)
                lts.add(if (g.linetypeIds.size == g.entityCount) g.linetypeIds[e] else 0)
                textMap[e]?.let { texts.addAll(it) }
                continue
            }
            val block = blocks[insert.blockName]
            if (block == null) {
                skipped++
                continue
            }
            val expanded = expandBlock(block, insert, texts, g.layerIds[e], g.colorIndices[e])
            for (en in expanded) {
                types.add(en.type)
                offsets.add(verts.size)
                counts.add(en.count)
                layerIds.add(g.layerIds[e])
                colors.add(en.color)
                widths.add(en.width)
                lts.add(en.linetype)
                for (v in en.vertices) verts.add(v)
            }
            if (expanded.isEmpty()) skipped++
        }

        return ExpandResult(
            GeometryModel(
                vertices = verts.toFloatArray(),
                entityTypes = types.toIntArray(),
                entityOffsets = offsets.toIntArray(),
                entityCounts = counts.toIntArray(),
                layerIds = layerIds.toIntArray(),
                colorIndices = colors.toIntArray(),
                lineWidths = widths.toFloatArray(),
                textEntities = texts,
                linetypeIds = lts.toIntArray(),
            ),
            skipped,
        )
    }

    private class ExpandedEntity(
        val type: Int,
        val vertices: FloatArray,
        val count: Int,
        val width: Float,
        val color: Int,
        val linetype: Int,
    )

    private fun expandBlock(
        block: BlockDefinition,
        insert: InsertRecord,
        texts: MutableList<TextEntity>,
        layerIndex: Int,
        insertColor: Int,
    ): List<ExpandedEntity> {
        val bg = block.model
        val rot = Math.toRadians(insert.rotation.toDouble())
        val c = cos(rot).toFloat()
        val s = sin(rot).toFloat()
        val sx = insert.scaleX
        val sy = insert.scaleY
        val tx = insert.x
        val ty = insert.y
        val rows = maxOf(1, insert.rows)
        val cols = maxOf(1, insert.cols)
        val out = ArrayList<ExpandedEntity>(bg.entityCount * rows * cols)
        for (r in 0 until rows) {
            for (col in 0 until cols) {
                // MINSERT 行列间距作用于块局部坐标，随插入一起旋转缩放
                val ox = col * insert.colSpacing
                val oy = r * insert.rowSpacing
                for (e in 0 until bg.entityCount) {
                    val off = bg.entityOffsets[e]
                    val n = bg.entityCounts[e]
                    val nv = n * 2
                    val tv = FloatArray(nv)
                    var i = 0
                    while (i < nv) {
                        val x = (bg.vertices[off + i] + ox) * sx
                        val y = (bg.vertices[off + i + 1] + oy) * sy
                        tv[i] = x * c - y * s + tx
                        tv[i + 1] = x * s + y * c + ty
                        i += 2
                    }
                    // 块内实体保留自身颜色；BYBLOCK(0) 继承插入实体的颜色
                    val color = bg.colorIndices[e].takeIf { it > 0 } ?: insertColor
                    out.add(ExpandedEntity(bg.entityTypes[e], tv, n, bg.lineWidths[e], color, bg.linetypeOf(e)))
                }
            }
        }
        val textScale = max(kotlin.math.abs(sx), kotlin.math.abs(sy))
        for (r in 0 until rows) {
            for (col in 0 until cols) {
                val ox = col * insert.colSpacing
                val oy = r * insert.rowSpacing
                for (t in bg.textEntities) {
                    val x = (t.insertX + ox) * sx
                    val y = (t.insertY + oy) * sy
                    texts.add(
                        TextEntity(
                            entityIndex = -1,
                            layerIndex = layerIndex,
                            content = t.content,
                            insertX = x * c - y * s + tx,
                            insertY = x * s + y * c + ty,
                            height = t.height * textScale,
                            rotation = t.rotation + insert.rotation,
                            align = t.align,
                            colorIndex = t.colorIndex.takeIf { it > 0 } ?: insertColor,
                            widthFactor = t.widthFactor,
                            verticalAlign = t.verticalAlign,
                            fitWidth = t.fitWidth * textScale,
                            obliqueSkew = t.obliqueSkew,
                            fontHint = t.fontHint,
                            fontFile = t.fontFile,
                        ),
                    )
                }
            }
        }
        // 块引用携带的 ATTRIB 属性文字：坐标为世界坐标（DXF 中由 CAD 写为绝对位置），
        // 直接输出；不可见属性仅用于 BOM，不绘制。
        for (a in insert.attribs) {
            if (a.invisible || a.value.isEmpty()) continue
            texts.add(
                TextEntity(
                    entityIndex = -1,
                    layerIndex = layerIndex,
                    content = a.value,
                    insertX = a.x,
                    insertY = a.y,
                    height = if (a.height > 0f) a.height else 2.5f,
                    rotation = a.rotation,
                    align = 0,
                    colorIndex = insertColor,
                    widthFactor = 1f,
                    verticalAlign = 0,
                    fitWidth = 0f,
                    obliqueSkew = 0f,
                    fontHint = 0,
                ),
            )
        }
        return out
    }

    private fun appendEntity(
        g: GeometryModel,
        e: Int,
        tx: Float,
        ty: Float,
        sx: Float,
        sy: Float,
        rotation: Float,
        verts: ArrayList<Float>,
        types: ArrayList<Int>,
        offsets: ArrayList<Int>,
        counts: ArrayList<Int>,
        layerIds: ArrayList<Int>,
        colors: ArrayList<Int>,
        widths: ArrayList<Float>,
    ) {
        val off = g.entityOffsets[e]
        val n = g.entityCounts[e]
        val rot = Math.toRadians(rotation.toDouble())
        val c = cos(rot).toFloat()
        val s = sin(rot).toFloat()
        types.add(g.entityTypes[e])
        offsets.add(verts.size)
        counts.add(n)
        layerIds.add(g.layerIds[e])
        colors.add(g.colorIndices[e])
        widths.add(g.lineWidths[e])
        var i = 0
        val nv = n * 2
        while (i < nv) {
            val x = g.vertices[off + i] * sx
            val y = g.vertices[off + i + 1] * sy
            verts.add(x * c - y * s + tx)
            verts.add(x * s + y * c + ty)
            i += 2
        }
    }

    private fun computeBounds(vertices: FloatArray): BoundingBox {
        if (vertices.isEmpty()) return BoundingBox(0f, 0f, 0f, 0f)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < vertices.size) {
            val x = vertices[i]
            val y = vertices[i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            i += 2
        }
        return BoundingBox(minX, minY, maxX, maxY)
    }
}

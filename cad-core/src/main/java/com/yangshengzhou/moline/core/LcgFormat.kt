package com.yangshengzhou.moline.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * lcg 二进制图纸格式（v2）。自描述，字段顺序即版本契约：
 * - v1：几何 + 文字 + 包围盒 + 统计
 * - v2：在 v1 基础上追加 图层表 / 块定义表 / INSERT 记录
 * - v3：文字实体追加 layerIndex（块展开文字无对应几何实体）
 * - v4：INSERT 记录追加 MINSERT 行列数与行列间距
 * - v5：追加可选的官方范围 extBounds（DXF $EXTMIN/$EXTMAX，仅有效性边界）
 * - v6：追加线型表 + 实体线型序号（含块几何），文字追加倾斜与字族提示
 * - v7：追加布局（PaperSpace）表：每布局 = 名称 + 几何 + INSERT + 包围盒
 * - v8：文字实体追加 fontFile（块/表格字体映射），修正 v7 漏写字段
 * - v9：几何模型追加块内 INSERT 记录（嵌套块递归展开所需）
 * - v10：布局页签支持图框分页（模型空间多图框切分），格式不变、仅作缓存失效
 * - v11：文字实体追加 bigFontFile（SHX 大字体配对）
 * - v12：几何模型追加 HATCH 填充环表（外环 + 孔洞，EVEN_ODD 填充所需）
 * - v13：文字实体追加 MTEXT 富文本样式片段（粗体/斜体/颜色/相对字高）
 * - v14：HATCH 填充环追加实心标志与图案定义（图案线族）
 *
 * 用于 parser 进程隔离时跨进程回传（ADR-005），也可作静态模型容器。
 */
object LcgFormat {
    private const val MAGIC = 0x3247434C // "LCG2"
    /** 格式版本：解析缓存键包含它，升级格式后旧缓存自然失效。 */
    const val VERSION = 14

    /** 单字符串上限：损坏缓存可能给出超大长度，直接分配会导致 OOM。 */
    private const val MAX_STRING_BYTES = 8 * 1024 * 1024
    /** 计数上限：损坏/截断缓存给出的超大 count 必须先拒绝，避免巨数组 OOM。 */
    private const val MAX_ENTITIES = 4_000_000
    private const val MAX_VERTICES = 64_000_000
    private const val MAX_TEXTS = 2_000_000
    private const val MAX_LINTYPE_SEGS = 64_000

    fun write(file: File, model: DrawingModel) {
        // 缓冲必要：逐 float 直写 FileOutputStream 会产生海量系统调用，大图写入可从秒级劣化到分钟级
        file.outputStream().buffered().use { write(it, model) }
    }

    fun read(file: File): DrawingModel? = try {
        file.inputStream().buffered().use { read(it) }
    } catch (e: Throwable) {
        null
    }

    private fun write(output: OutputStream, model: DrawingModel) {
        val b = DataOutputStream(output)
        b.writeInt(MAGIC)
        b.writeInt(VERSION)
        b.writeInt(model.geometry.entityCount)
        b.writeInt(model.geometry.vertices.size)
        b.writeInt(model.geometry.textEntities.size)
        b.writeInt(model.skippedCount)
        b.writeInt(model.layers.size)
        b.writeInt(model.blocks.size)
        b.writeInt(model.inserts.size)
        b.writeInt(model.linetypes.size)
        for (p in model.linetypes) {
            b.writeInt(p.size)
            for (v in p) b.writeFloat(v)
        }

        writeGeometry(b, model.geometry)
        b.writeFloat(model.bounds.minX)
        b.writeFloat(model.bounds.minY)
        b.writeFloat(model.bounds.maxX)
        b.writeFloat(model.bounds.maxY)
        val ext = model.extBounds
        b.writeBoolean(ext != null)
        if (ext != null) {
            b.writeFloat(ext.minX)
            b.writeFloat(ext.minY)
            b.writeFloat(ext.maxX)
            b.writeFloat(ext.maxY)
        }

        for (l in model.layers) {
            writeString(b, l.name)
            b.writeInt(l.colorIndex)
            b.writeBoolean(l.isFrozen)
        }
        for (blk in model.blocks.values) {
            writeString(b, blk.name)
            b.writeFloat(blk.baseX)
            b.writeFloat(blk.baseY)
            b.writeInt(blk.model.entityCount)
            b.writeInt(blk.model.vertices.size)
            b.writeInt(blk.model.textEntities.size)
            writeGeometry(b, blk.model)
        }
        for (i in model.inserts) {
            b.writeInt(i.entityIndex)
            writeString(b, i.blockName)
            b.writeFloat(i.x)
            b.writeFloat(i.y)
            b.writeFloat(i.scaleX)
            b.writeFloat(i.scaleY)
            b.writeFloat(i.rotation)
            b.writeInt(i.rows)
            b.writeInt(i.cols)
            b.writeFloat(i.rowSpacing)
            b.writeFloat(i.colSpacing)
        }
        b.writeInt(model.layouts.size)
        for (layout in model.layouts) {
            writeString(b, layout.name)
            b.writeInt(layout.geometry.entityCount)
            b.writeInt(layout.geometry.vertices.size)
            b.writeInt(layout.geometry.textEntities.size)
            writeGeometry(b, layout.geometry)
            b.writeInt(layout.inserts.size)
            for (i in layout.inserts) {
                b.writeInt(i.entityIndex)
                writeString(b, i.blockName)
                b.writeFloat(i.x)
                b.writeFloat(i.y)
                b.writeFloat(i.scaleX)
                b.writeFloat(i.scaleY)
                b.writeFloat(i.rotation)
                b.writeInt(i.rows)
                b.writeInt(i.cols)
                b.writeFloat(i.rowSpacing)
                b.writeFloat(i.colSpacing)
            }
            b.writeFloat(layout.bounds.minX)
            b.writeFloat(layout.bounds.minY)
            b.writeFloat(layout.bounds.maxX)
            b.writeFloat(layout.bounds.maxY)
        }
        b.flush()
    }

    private fun read(input: InputStream): DrawingModel {
        val b = DataInputStream(input)
        require(b.readInt() == MAGIC) { "not an lcg file" }
        require(b.readInt() == VERSION) { "unsupported lcg version" }
        val entityCount = b.readInt()
        val vertexCount = b.readInt()
        val textCount = b.readInt()
        val skippedCount = b.readInt()
        val layerCount = b.readInt()
        val blockCount = b.readInt()
        val insertCount = b.readInt()
        val linetypeCount = b.readInt()
        require(entityCount in 0..MAX_ENTITIES) { "entityCount out of range: $entityCount" }
        require(vertexCount in 0..MAX_VERTICES) { "vertexCount out of range: $vertexCount" }
        require(textCount in 0..MAX_TEXTS) { "textCount out of range: $textCount" }
        require(layerCount in 0..MAX_ENTITIES) { "layerCount out of range: $layerCount" }
        require(blockCount in 0..MAX_ENTITIES) { "blockCount out of range: $blockCount" }
        require(insertCount in 0..MAX_ENTITIES) { "insertCount out of range: $insertCount" }
        require(linetypeCount in 0..MAX_ENTITIES) { "linetypeCount out of range: $linetypeCount" }
        val linetypes = ArrayList<FloatArray>(linetypeCount)
        repeat(linetypeCount) {
            val n = b.readInt()
            require(n in 0..MAX_LINTYPE_SEGS) { "linetype segment count out of range: $n" }
            linetypes.add(FloatArray(n) { b.readFloat() })
        }

        val g = readGeometry(b, entityCount, vertexCount, textCount)
        val bounds = BoundingBox(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat())
        val extBounds = if (b.readBoolean()) {
            BoundingBox(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat())
        } else {
            null
        }

        val layers = ArrayList<Layer>(layerCount)
        repeat(layerCount) {
            layers.add(Layer(it, readString(b), b.readInt(), b.readBoolean()))
        }
        validateLayerIds(g, layerCount)
        val blocks = LinkedHashMap<String, BlockDefinition>(blockCount)
        repeat(blockCount) {
            val name = readString(b)
            val baseX = b.readFloat()
            val baseY = b.readFloat()
            val bg = readGeometry(b, b.readInt(), b.readInt(), b.readInt())
            blocks[name] = BlockDefinition(name, baseX, baseY, bg)
        }
        val inserts = ArrayList<InsertRecord>(insertCount)
        repeat(insertCount) {
            inserts.add(readInsert(b))
        }
        val layoutCount = b.readInt()
        require(layoutCount in 0..MAX_ENTITIES) { "layoutCount out of range: $layoutCount" }
        val layouts = ArrayList<LayoutPage>(layoutCount)
        repeat(layoutCount) {
            val name = readString(b)
            val g = readGeometry(b, b.readInt(), b.readInt(), b.readInt())
            validateLayerIds(g, layerCount)
            val li = b.readInt()
            require(li in 0..MAX_ENTITIES) { "layout insert count out of range: $li" }
            val layoutInserts = ArrayList<InsertRecord>(li)
            repeat(li) { layoutInserts.add(readInsert(b)) }
            val bounds = BoundingBox(b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat())
            layouts.add(LayoutPage(name, g, layoutInserts, bounds))
        }

        return DrawingModel(
            geometry = g,
            layers = layers,
            blocks = blocks,
            inserts = inserts,
            bounds = bounds,
            extBounds = extBounds,
            skippedCount = skippedCount,
            stats = ParseStats("lcg", 0L, entityCount, skippedCount),
            linetypes = linetypes,
            layouts = layouts,
        )
    }

    /** 损坏缓存的 layerId 越界会让渲染层 layers[index] 崩溃，读取时统一拒绝。 */
    private fun validateLayerIds(g: GeometryModel, layerCount: Int) {
        for (id in g.layerIds) {
            require(id in 0 until layerCount) { "layerId out of range: $id" }
        }
    }

    private fun readInsert(b: DataInputStream): InsertRecord = InsertRecord(
        entityIndex = b.readInt(),
        blockName = readString(b),
        x = b.readFloat(),
        y = b.readFloat(),
        scaleX = b.readFloat(),
        scaleY = b.readFloat(),
        rotation = b.readFloat(),
        rows = b.readInt(),
        cols = b.readInt(),
        rowSpacing = b.readFloat(),
        colSpacing = b.readFloat(),
    )

    private fun writeGeometry(b: DataOutputStream, g: GeometryModel) {
        writeIntArray(b, g.entityTypes)
        writeIntArray(b, g.entityOffsets)
        writeIntArray(b, g.entityCounts)
        writeIntArray(b, g.layerIds)
        writeIntArray(b, g.colorIndices)
        // 手工构建的模型可能缺线型数组（长度 0），写零填充保持与实体数对齐
        if (g.linetypeIds.size == g.entityCount) {
            writeIntArray(b, g.linetypeIds)
        } else {
            writeIntArray(b, IntArray(g.entityCount))
        }
        for (w in g.lineWidths) b.writeFloat(w)
        for (v in g.vertices) b.writeFloat(v)
        for (t in g.textEntities) {
            b.writeInt(t.entityIndex)
            b.writeInt(t.layerIndex)
            writeString(b, t.content)
            b.writeFloat(t.insertX)
            b.writeFloat(t.insertY)
            b.writeFloat(t.height)
            b.writeFloat(t.rotation)
            b.writeInt(t.align)
            b.writeInt(t.colorIndex)
            b.writeFloat(t.widthFactor)
            b.writeInt(t.verticalAlign)
            b.writeFloat(t.fitWidth)
            b.writeFloat(t.obliqueSkew)
            b.writeInt(t.fontHint)
            writeString(b, t.fontFile)
            writeString(b, t.bigFontFile)
            b.writeInt(t.runs.size)
            for (r in t.runs) {
                writeString(b, r.text)
                b.writeInt((if (r.bold) 1 else 0) or (if (r.italic) 2 else 0))
                b.writeInt(r.colorIndex)
                b.writeFloat(r.heightScale)
            }
        }
        b.writeInt(g.inserts.size)
        for (i in g.inserts) {
            b.writeInt(i.entityIndex)
            writeString(b, i.blockName)
            b.writeFloat(i.x)
            b.writeFloat(i.y)
            b.writeFloat(i.scaleX)
            b.writeFloat(i.scaleY)
            b.writeFloat(i.rotation)
            b.writeInt(i.rows)
            b.writeInt(i.cols)
            b.writeFloat(i.rowSpacing)
            b.writeFloat(i.colSpacing)
        }
        b.writeInt(g.hatchLoops.size)
        for (h in g.hatchLoops) {
            b.writeInt(h.entityIndex)
            b.writeBoolean(h.solidFill)
            b.writeInt(h.loops.size)
            for (lp in h.loops) writeFloatArray(b, lp)
            val p = h.pattern
            b.writeBoolean(p != null)
            if (p != null) {
                b.writeInt(p.lines.size)
                for (pl in p.lines) {
                    b.writeFloat(pl.angle)
                    b.writeFloat(pl.originX)
                    b.writeFloat(pl.originY)
                    b.writeFloat(pl.offsetX)
                    b.writeFloat(pl.offsetY)
                    writeFloatArray(b, pl.dashes)
                }
            }
        }
    }

    private fun readGeometry(b: DataInputStream, entityCount: Int, vertexCount: Int, textCount: Int): GeometryModel {
        require(entityCount in 0..MAX_ENTITIES) { "entityCount out of range: $entityCount" }
        require(vertexCount in 0..MAX_VERTICES) { "vertexCount out of range: $vertexCount" }
        require(textCount in 0..MAX_TEXTS) { "textCount out of range: $textCount" }
        val types = readIntArray(b, entityCount)
        val offsets = readIntArray(b, entityCount)
        val counts = readIntArray(b, entityCount)
        val layerIds = readIntArray(b, entityCount)
        val colors = readIntArray(b, entityCount)
        val lts = readIntArray(b, entityCount)
        val widths = FloatArray(entityCount) { b.readFloat() }
        val vertices = FloatArray(vertexCount) { b.readFloat() }
        val texts = ArrayList<TextEntity>(textCount)
        repeat(textCount) {
            texts.add(
                TextEntity(
                    entityIndex = b.readInt(),
                    layerIndex = b.readInt(),
                    content = readString(b),
                    insertX = b.readFloat(),
                    insertY = b.readFloat(),
                    height = b.readFloat(),
                    rotation = b.readFloat(),
                    align = b.readInt(),
                    colorIndex = b.readInt(),
                    widthFactor = b.readFloat(),
                    verticalAlign = b.readInt(),
                    fitWidth = b.readFloat(),
                    obliqueSkew = b.readFloat(),
                    fontHint = b.readInt(),
                    fontFile = readString(b),
                    bigFontFile = readString(b),
                    runs = run {
                        val n = b.readInt()
                        require(n in 0..MAX_ENTITIES) { "run count out of range: $n" }
                        ArrayList<TextRun>(n).apply {
                            repeat(n) {
                                val text = readString(b)
                                val flags = b.readInt()
                                add(
                                    TextRun(
                                        text = text,
                                        bold = (flags and 1) != 0,
                                        italic = (flags and 2) != 0,
                                        colorIndex = b.readInt(),
                                        heightScale = b.readFloat(),
                                    ),
                                )
                            }
                        }
                    },
                ),
            )
        }
        val insertCount = b.readInt()
        require(insertCount in 0..MAX_ENTITIES) { "insertCount out of range: $insertCount" }
        val ins = ArrayList<InsertRecord>(insertCount)
        repeat(insertCount) { ins.add(readInsert(b)) }
        val hatchCount = b.readInt()
        require(hatchCount in 0..MAX_ENTITIES) { "hatch count out of range: $hatchCount" }
        val hatches = ArrayList<HatchLoops>(hatchCount)
        repeat(hatchCount) {
            val entityIndex = b.readInt()
            val solidFill = b.readBoolean()
            val loopCount = b.readInt()
            require(loopCount in 0..MAX_ENTITIES) { "hatch loop count out of range: $loopCount" }
            val loops = ArrayList<FloatArray>(loopCount)
            repeat(loopCount) { loops.add(readFloatArray(b)) }
            val hasPattern = b.readBoolean()
            val pattern = if (hasPattern) {
                val lineCount = b.readInt()
                require(lineCount in 0..MAX_ENTITIES) { "hatch pattern line count out of range: $lineCount" }
                val lines = ArrayList<HatchPatternLine>(lineCount)
                repeat(lineCount) {
                    lines.add(
                        HatchPatternLine(
                            b.readFloat(), b.readFloat(), b.readFloat(),
                            b.readFloat(), b.readFloat(), readFloatArray(b),
                        ),
                    )
                }
                HatchPattern(lines)
            } else {
                null
            }
            hatches.add(HatchLoops(entityIndex, loops, solidFill, pattern))
        }
        return GeometryModel(vertices, types, offsets, counts, layerIds, colors, widths, texts, lts, ins, hatches)
    }

    private fun writeFloatArray(b: DataOutputStream, a: FloatArray) {
        b.writeInt(a.size)
        for (v in a) b.writeFloat(v)
    }

    private fun readFloatArray(b: DataInputStream): FloatArray {
        val n = b.readInt()
        require(n in 0..MAX_VERTICES) { "float array length out of range: $n" }
        return FloatArray(n) { b.readFloat() }
    }

    private fun writeIntArray(b: DataOutputStream, a: IntArray) {
        b.writeInt(a.size)
        for (v in a) b.writeInt(v)
    }

    private fun readIntArray(b: DataInputStream, count: Int): IntArray {
        val n = b.readInt()
        require(n == count) { "int array length mismatch: $n != $count" }
        val a = IntArray(n)
        for (i in 0 until n) a[i] = b.readInt()
        return a
    }

    private fun writeString(b: DataOutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        b.writeInt(bytes.size)
        b.write(bytes)
    }

    private fun readString(b: DataInputStream): String {
        val n = b.readInt()
        require(n in 0..MAX_STRING_BYTES) { "string length out of range: $n" }
        val bytes = ByteArray(n)
        b.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}

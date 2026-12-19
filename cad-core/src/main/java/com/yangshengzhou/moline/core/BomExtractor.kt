package com.yangshengzhou.moline.core

/**
 * 从图纸块引用中提取属性（ATTRIB）生成 BOM 数据。
 * 按块名分组，保留属性出现顺序与实例明细，供 UI 展示与 CSV 导出复用。
 */
object BomExtractor {

    /** 单个块引用实例的属性行（属性顺序与图纸一致）。 */
    data class Row(
        val blockName: String,
        val attribs: List<Pair<String, String>>,
        val recordIndex: Int,
    )

    /** 同名块引用的汇总：出现次数、属性标签并集及各标签取值集合。 */
    data class Group(
        val blockName: String,
        val count: Int,
        val tags: List<Pair<String, List<String>>>,
        val rows: List<Row>,
    )

    fun extract(model: DrawingModel): List<Group> {
        val order = ArrayList<String>()
        val groups = LinkedHashMap<String, ArrayList<Int>>()
        model.inserts.forEachIndexed { idx, ins ->
            if (ins.attribs.isEmpty()) return@forEachIndexed
            if (!groups.containsKey(ins.blockName)) {
                groups[ins.blockName] = ArrayList()
                order.add(ins.blockName)
            }
            groups[ins.blockName]!!.add(idx)
        }
        return order.map { name ->
            val idxs = groups[name] ?: emptyList()
            val rows = idxs.map { i ->
                val ins = model.inserts[i]
                Row(ins.blockName, ins.attribs.map { it.tag to it.value }, i)
            }
            val tagOrder = ArrayList<String>()
            for (r in rows) {
                for ((t, _) in r.attribs) if (!tagOrder.contains(t)) tagOrder.add(t)
            }
            val tags = tagOrder.map { t ->
                val values = LinkedHashSet<String>()
                for (r in rows) r.attribs.firstOrNull { it.first == t }?.let { values.add(it.second) }
                t to values.toList()
            }
            Group(name, rows.size, tags, rows)
        }
    }

    /**
     * 导出 CSV：每行一个块引用实例，列为块名 + 全图属性标签并集。
     * 标签顺序按首现；缺失属性留空。
     */
    fun toCsv(model: DrawingModel): String {
        val groups = extract(model)
        if (groups.isEmpty()) return ""
        val tagOrder = ArrayList<String>()
        for (g in groups) for ((t, _) in g.tags) if (!tagOrder.contains(t)) tagOrder.add(t)
        val sb = StringBuilder()
        sb.append("Block")
        for (t in tagOrder) sb.append(',').append(cell(t))
        sb.append('\n')
        for (g in groups) {
            for (r in g.rows) {
                sb.append(cell(g.blockName))
                val values = HashMap<String, String>()
                for ((k, v) in r.attribs) values.putIfAbsent(k, v)
                for (t in tagOrder) sb.append(',').append(cell(values[t] ?: ""))
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    private fun cell(s: String): String {
        // CSV 公式注入防护：以 = + - @ 或制表/回车开头的内容在 Excel/WPS 中会被当作公式执行，
        // 统一加单引号前缀转义为纯文本（不改变正常值）。
        val neutralized = if (s.isNotEmpty() && (
                s[0] == '=' || s[0] == '+' || s[0] == '-' || s[0] == '@' ||
                    s[0] == '\t' || s[0] == '\r'
                )
        ) "'$s" else s
        return if (neutralized.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + neutralized.replace("\"", "\"\"") + "\""
        } else {
            neutralized
        }
    }
}

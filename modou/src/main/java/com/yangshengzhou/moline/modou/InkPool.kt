package com.yangshengzhou.moline.modou

/**
 * 显示列表缓存（"砚池"）：按瓦片键做 LRU，字节预算封顶。
 *
 * 分层缓存的第二层：第一层是几何（cad-core 的 DrawingModel，解析后不可变），
 * 这一层是"几何 → 可渲染顶点"的产物。平移缩放都不触碰它，只有图层过滤 /
 * 颜色模式变化才整体失效。
 */
class InkPool(private val maxBytes: Long = 96L * 1024 * 1024) {

    private class Entry(val tile: InkTile, val bytes: Long)

    private val map = object : LinkedHashMap<Long, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>?): Boolean = false
    }

    var bytes: Long = 0L
        private set

    var hits: Long = 0L
        private set
    var misses: Long = 0L
        private set
    var evictions: Long = 0L
        private set

    val size: Int get() = map.size

    fun get(key: Long): InkTile? {
        val e = map[key]
        if (e == null) {
            misses++
            return null
        }
        hits++
        return e.tile
    }

    fun contains(key: Long): Boolean = map.containsKey(key)

    /** 移除单个瓦片（增量失效用）；返回是否真的移除了。 */
    fun remove(key: Long): Boolean {
        val e = map.remove(key) ?: return false
        bytes -= e.bytes
        return true
    }

    fun put(tile: InkTile) {
        val old = map.put(tile.key, Entry(tile, tile.byteSize))
        bytes += tile.byteSize
        if (old != null) bytes -= old.bytes
        trim()
    }

    fun clear() {
        map.clear()
        bytes = 0L
    }

    fun resetStats() {
        hits = 0
        misses = 0
        evictions = 0
    }

    private fun trim() {
        if (bytes <= maxBytes) return
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) {
            val e = it.next()
            bytes -= e.value.bytes
            it.remove()
            evictions++
        }
    }
}

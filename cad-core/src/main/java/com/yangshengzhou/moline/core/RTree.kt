package com.yangshengzhou.moline.core

/**
 * STR（Sort-Tile-Recursive）批量装载 R-tree，扇出 [FANOUT]。
 * 构建完成后只读查询，渲染线程无锁调用。
 */
class RTree private constructor(
    private val nodeBounds: ArrayList<BoundingBox>,
    private val nodeChildren: ArrayList<IntArray?>, // 内部节点存子节点索引；叶子为 null
    private val leafData: ArrayList<IntArray>,
    private val root: Int,
    private val entityBounds: (Int) -> BoundingBox,
) {
    fun queryVisible(rect: BoundingBox, out: ArrayList<Int>) {
        out.clear()
        queryNode(root, rect, out)
    }

    private fun queryNode(node: Int, rect: BoundingBox, out: ArrayList<Int>) {
        // 空树哨兵（build 无实体时 root=-1），避免访问空 nodeBounds
        if (node < 0) return
        if (!intersects(nodeBounds[node], rect)) return
        val children = nodeChildren[node]
        if (children == null) {
            val data = leafData[node]
            for (e in data) {
                if (intersects(entityBounds(e), rect)) out.add(e)
            }
        } else {
            for (c in children) queryNode(c, rect, out)
        }
    }

    companion object {
        const val FANOUT = 16
        private const val LEAF_BASE = 1_000_000_000

        fun build(boundsProvider: (Int) -> BoundingBox, count: Int): RTree {
            val nodeBounds = ArrayList<BoundingBox>()
            val nodeChildren = ArrayList<IntArray?>()
            val leafData = ArrayList<IntArray>()

            // 叶子层：每 FANOUT 个实体一片
            val leaves = ArrayList<IntArray>()
            var i = 0
            while (i < count) {
                val end = minOf(i + FANOUT, count)
                val arr = IntArray(end - i)
                for (k in 0 until arr.size) arr[k] = i + k
                leaves.add(arr)
                i = end
            }

            // 节点索引：0..n-1 叶子，之后是内部节点
            val leafBounds = leaves.map { leaf ->
                var b = boundsProvider(leaf[0])
                for (k in 1 until leaf.size) b = b.union(boundsProvider(leaf[k]))
                b
            }

            // 先把叶子挂进 node 数组
            for ((idx, leaf) in leaves.withIndex()) {
                nodeBounds.add(leafBounds[idx])
                nodeChildren.add(null)
                leafData.add(leaf)
            }

            var currentLevel = leaves.indices.toList() // 存 node 索引
            while (currentLevel.size > 1) {
                val next = ArrayList<Int>()
                var j = 0
                while (j < currentLevel.size) {
                    val end = minOf(j + FANOUT, currentLevel.size)
                    val group = currentLevel.subList(j, end)
                    var b = nodeBounds[group[0]]
                    for (k in 1 until group.size) b = b.union(nodeBounds[group[k]])
                    val node = nodeBounds.size
                    nodeBounds.add(b)
                    nodeChildren.add(group.toIntArray())
                    leafData.add(IntArray(0))
                    next.add(node)
                    j = end
                }
                currentLevel = next
            }
            // count=0 时无叶子，哨兵 root=-1
            val root = if (currentLevel.isEmpty()) -1 else currentLevel[0]
            return RTree(nodeBounds, nodeChildren, leafData, root, boundsProvider)
        }

        private fun intersects(a: BoundingBox, b: BoundingBox): Boolean =
            a.minX <= b.maxX && a.maxX >= b.minX && a.minY <= b.maxY && a.maxY >= b.minY
    }
}

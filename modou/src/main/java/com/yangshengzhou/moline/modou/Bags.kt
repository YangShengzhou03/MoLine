package com.yangshengzhou.moline.modou

/** 可增长的 int 数组袋，用来在构建阶段收集索引，避免 ArrayList<Integer> 的装箱开销。 */
class IntBag(initialCapacity: Int = 256) {
    var data: IntArray = IntArray(initialCapacity)
        private set
    var size: Int = 0
        private set

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun addAll(values: IntArray, offset: Int = 0, count: Int = values.size) {
        ensure(size + count)
        System.arraycopy(values, offset, data, size, count)
        size += count
    }

    fun clear() {
        size = 0
    }

    private fun ensure(capacity: Int) {
        if (capacity <= data.size) return
        var cap = data.size
        while (cap < capacity) cap *= 2
        data = data.copyOf(cap)
    }

    fun toArray(): IntArray = data.copyOf(size)
}

/** 可增长的 float 数组袋。 */
class FloatBag(initialCapacity: Int = 512) {
    var data: FloatArray = FloatArray(initialCapacity)
        private set
    var size: Int = 0
        private set

    fun add(value: Float) {
        ensure(size + 1)
        data[size++] = value
    }

    fun add4(a: Float, b: Float, c: Float, d: Float) {
        ensure(size + 4)
        data[size] = a
        data[size + 1] = b
        data[size + 2] = c
        data[size + 3] = d
        size += 4
    }

    fun addAll(values: FloatArray, offset: Int = 0, count: Int = values.size) {
        ensure(size + count)
        System.arraycopy(values, offset, data, size, count)
        size += count
    }

    fun clear() {
        size = 0
    }

    private fun ensure(capacity: Int) {
        if (capacity <= data.size) return
        var cap = data.size
        while (cap < capacity) cap *= 2
        data = data.copyOf(cap)
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

package com.yangshengzhou.moline.engine

/**
 * 查看器覆盖层状态：测量取点 + 属性选中（ADR-012 / ADR-013）。
 *
 * 测量模式：
 * - LENGTH：两点测距，取满 2 个点即出结果，后续点击忽略；
 * - POLYLINE：连续测量，逐点累计长度，靠近首点自动闭合为周长；
 * - AREA：逐点圈定闭合区域，显示面积（闭合后同时给出周长）；
 * - DISTANCE：点到实体距离，先点参考点、再点目标实体；
 * - DIAMETER：直径测量，点击圆/椭圆自动识别并显示直径；
 * - INSPECT：属性拾取。
 */
class MeasureOverlay {

    enum class Mode { NONE, LENGTH, POLYLINE, AREA, DISTANCE, DIAMETER, INSPECT }

    /** 测量取点（世界坐标 x,y 成对存放）；LENGTH 模式最多 2 点，其他模式不限。 */
    @Volatile
    var points: FloatArray = FloatArray(0)

    @Volatile
    var mode: Mode = Mode.NONE

    /** 属性/直径/点到线模式选中的实体下标；-1 表示无选中（ADR-013）。 */
    @Volatile
    var selection: Int = -1

    @Volatile
    var label: String? = null

    /** POLYLINE/AREA：首尾已闭合（闭合后不再追加取点）。 */
    @Volatile
    var closed: Boolean = false

    /** 当前对象捕捉候选（世界坐标 + 类型）；null = 未吸附。 */
    @Volatile
    var snap: MeasureMath.SnapCandidate? = null

    /** DISTANCE：参考点（第一次点击）与目标实体最近点。 */
    @Volatile
    var hasReference: Boolean = false
    @Volatile
    var referenceX: Float = 0f
    @Volatile
    var referenceY: Float = 0f
    @Volatile
    var targetX: Float = 0f
    @Volatile
    var targetY: Float = 0f

    /** LENGTH 模式是否已取满两点（两点间距离已得出）。 */
    val lengthComplete: Boolean
        get() = mode == Mode.LENGTH && points.size >= 4

    fun clear() {
        points = FloatArray(0)
        label = null
        selection = -1
        closed = false
        snap = null
        hasReference = false
        referenceX = 0f
        referenceY = 0f
        targetX = 0f
        targetY = 0f
    }
}

package com.yangshengzhou.moline.modou

/**
 * 相机（对标 ODA 的 `OdGsView` 视图矩阵，但只有平移+等比缩放：2D 看图不需要旋转矩阵）。
 *
 * 精度策略（这是"不抖、不断线"的关键）：
 * - 世界坐标一律 **double**，参数量只有一个世界原点 + 缩放；
 * - 屏幕坐标 = `(world - origin) * scale`，减法在 double 里做完，得到的偏移量级等于屏幕尺寸，
 *   再转成 float 交给 GPU 就永远只有几千像素的误差，不会出现 float 直接乘大坐标时的抖动。
 * - 每个渲染瓦片还有自己的世界原点（[InkTile.originX]），顶点存的是相对瓦片的 float 偏移，
 *   瓦片偏移同样在 double 里算完再转 float。
 */
class ModouCamera {
    /** 视口尺寸（px） */
    @Volatile
    var viewWidth: Float = 0f

    @Volatile
    var viewHeight: Float = 0f

    /** 每世界单位对应的像素数 */
    @Volatile
    var scale: Double = 1.0
        private set

    /** 屏幕左上角对应的世界坐标 */
    @Volatile
    var originX: Double = 0.0

    @Volatile
    var originY: Double = 0.0

    val minScale: Double = 1e-12
    val maxScale: Double = 1e9

    fun screenX(worldX: Double): Float = ((worldX - originX) * scale).toFloat()

    fun screenY(worldY: Double): Float = ((originY - worldY) * scale).toFloat()

    fun worldX(screenX: Float): Double = originX + screenX / scale

    fun worldY(screenY: Float): Double = originY - screenY / scale

    /** 按像素平移（手指拖动时 dx/dy 就是手指位移的反向）。 */
    fun panByPx(dxPx: Float, dyPx: Float) {
        if (scale <= 0.0) return
        originX -= dxPx / scale
        originY += dyPx / scale
    }

    /** 以屏幕上某点为锚缩放，锚点下的世界坐标保持不动。 */
    fun zoomBy(factor: Double, anchorX: Float, anchorY: Float) {
        if (factor <= 0.0 || !factor.isFinite()) return
        val wx = worldX(anchorX)
        val wy = worldY(anchorY)
        scale = (scale * factor).coerceIn(minScale, maxScale)
        originX = wx - anchorX / scale
        originY = wy + anchorY / scale
    }

    /** 直接设定缩放（供恢复视图状态 / 按钮定点缩放之外的场景）。 */
    fun setScale(value: Double) {
        if (!value.isFinite() || value <= 0.0) return
        scale = value.coerceIn(minScale, maxScale)
    }

    /** 把世界点移到视口中心，可同时设定缩放（文字定位用）。 */
    fun focusOn(worldX: Double, worldY: Double, targetScale: Double? = null) {
        targetScale?.let { setScale(it) }
        val w = viewWidth.toDouble()
        val h = viewHeight.toDouble()
        if (w <= 0.0 || h <= 0.0) {
            originX = worldX
            originY = worldY
            return
        }
        originX = worldX - w / (2 * scale)
        originY = worldY + h / (2 * scale)
    }

    /** 按 1:1（100%，1 图纸单位 = 1 像素）打开，并把世界点放在视口中心：只可见细节、首屏加载少。 */
    fun actualSize(worldX: Double, worldY: Double) {
        setScale(1.0)
        focusOn(worldX, worldY)
    }

    /** 适配视图：把给定世界矩形放进来，[marginRatio] 是四周留白比例。 */
    fun fit(
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
        marginRatio: Double = 0.06,
    ) {
        val w = viewWidth.toDouble()
        val h = viewHeight.toDouble()
        if (w <= 0.0 || h <= 0.0) return
        val spanX = (maxX - minX).coerceAtLeast(1e-9)
        val spanY = (maxY - minY).coerceAtLeast(1e-9)
        val usableW = w * (1.0 - 2 * marginRatio)
        val usableH = h * (1.0 - 2 * marginRatio)
        scale = minOf(usableW / spanX, usableH / spanY).coerceIn(minScale, maxScale)
        val cx = (minX + maxX) * 0.5
        val cy = (minY + maxY) * 0.5
        originX = cx - w / (2 * scale)
        originY = cy + h / (2 * scale)
    }

    /** 可见世界矩形 → `[minX, minY, maxX, maxY]`。 */
    fun visibleRect(out: DoubleArray) {
        require(out.size >= 4)
        out[0] = originX
        out[3] = originY
        out[2] = originX + viewWidth / scale
        out[1] = originY - viewHeight / scale
    }

    /** 视口是否与给定世界矩形相交（粗裁剪，代价几次比较）。 */
    fun intersects(minX: Double, minY: Double, maxX: Double, maxY: Double, padPx: Float = 0f): Boolean {
        val pad = padPx / scale
        val vMinX = originX - pad
        val vMaxX = originX + viewWidth / scale + pad
        val vMinY = originY - viewHeight / scale - pad
        val vMaxY = originY + pad
        return maxX >= vMinX && minX <= vMaxX && maxY >= vMinY && minY <= vMaxY
    }

    fun snapshot(): CameraSnapshot = CameraSnapshot(
        scale = scale.toFloat(),
        originX = originX,
        originY = originY,
        viewWidth = viewWidth,
        viewHeight = viewHeight,
    )

    fun restore(snapshot: CameraSnapshot) {
        scale = snapshot.scale.toDouble().coerceIn(minScale, maxScale)
        originX = snapshot.originX
        originY = snapshot.originY
        viewWidth = snapshot.viewWidth
        viewHeight = snapshot.viewHeight
    }
}

/** 相机快照，供 UI 侧读取（缩放百分比、坐标显示等）。 */
data class CameraSnapshot(
    val scale: Float,
    val originX: Double,
    val originY: Double,
    val viewWidth: Float,
    val viewHeight: Float,
)

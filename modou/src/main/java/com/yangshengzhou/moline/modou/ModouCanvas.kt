package com.yangshengzhou.moline.modou

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import com.yangshengzhou.moline.core.DrawingModel
import com.yangshengzhou.moline.core.Layer

/**
 * 画布容器：GL 画线/填充 + Canvas 画文字，两层共用同一个相机。
 *
 * 为什么要两层：线/填充要 GPU（几十万段一次提交），文字要矢量清晰度（任意字号不糊），
 * 两种诉求拆成两层最省事；相机是唯一真源，文字层每帧跟着重画。
 */
class ModouCanvas @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    val glView = ModouView(context)
    private val textOverlay = ModouTextOverlay(context)

    private var model: DrawingModel? = null

    /** 画布底色（0xAARRGGBB）。 */
    var canvasBackground: Int = 0xFFFFFFFF.toInt()
        set(value) {
            field = value
            glView.setCanvasBackground(value)
        }

    /** 相机变化回调（主线程）：供测量、标注等 Compose 叠层重绘。 */
    var onCameraChanged: (() -> Unit)? = null

    /** 渲染线程每帧都会回调相机变化；合并成一次主线程 post，避免拖动时消息队列被刷爆。 */
    private val notifyPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private val notifyRunnable = Runnable {
        notifyPending.set(false)
        textOverlay.invalidate()
        onCameraChanged?.invoke()
    }

    /** 轻点回调（主线程，纯点击不含拖动）。 */
    var onTap: ((Float, Float) -> Unit)? = null
        set(value) {
            field = value
            glView.tapListener = value
        }

    init {
        addView(glView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(textOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        glView.cameraListener = { notifyCamera() }
    }

    private fun notifyCamera() {
        if (notifyPending.compareAndSet(false, true)) post(notifyRunnable)
    }

    fun setDrawing(
        model: DrawingModel,
        styleSource: ModouStyleSource,
        textStyle: ModouTextStyle,
    ) {
        this.model = model
        val hatches = model.geometry.hatchLoops
        android.util.Log.i(
            "Modou",
            "图纸：实体=${model.entityCount} 填充=${hatches.size} " +
                "实心=${hatches.count { it.solidFill }} 图案=${hatches.count { !it.solidFill && it.pattern != null }}",
        )
        glView.setDrawing(model, styleSource)
        textOverlay.bind(model, glView.camera, textStyle)
        glView.cameraListener = { notifyCamera() }
    }

    fun setHiddenLayers(hidden: Set<Int>) {
        glView.setHiddenLayers(hidden)
        textOverlay.setHiddenLayers(hidden)
    }

    fun layers(): List<Layer> = model?.layers ?: emptyList()

    fun fitToView() = glView.fitToView()

    /** 打开图纸时的默认视图：大图纸按 1:1 停在图纸中心，小图纸整图适配。 */
    fun startActualSize() = glView.startActualSize()

    fun setGridVisible(on: Boolean) = glView.setGridVisible(on)

    fun focusOn(worldX: Double, worldY: Double, targetScale: Double? = null) =
        glView.focusOn(worldX, worldY, targetScale)

    fun zoomBy(factor: Double) = glView.zoomBy(factor)

    fun snapshot(): CameraSnapshot = glView.cameraSnapshot()

    fun stats(): ModouStats? = glView.stats()

    fun pick(screenX: Float, screenY: Float, tolerancePx: Float = 10f): ModouPicker.Pick? =
        glView.pick(screenX, screenY, tolerancePx)

    fun snap(screenX: Float, screenY: Float, tolerancePx: Float = 18f): ModouPicker.Snap? =
        glView.snap(screenX, screenY, tolerancePx)

    /** 恢复视图（上次的缩放与原点）。 */
    fun restoreView(scale: Float, originX: Double, originY: Double) =
        glView.restoreView(scale, originX, originY)

    /** 当前相机快照（保存视图状态用）。 */
    fun cameraSnapshot(): CameraSnapshot = glView.cameraSnapshot()

    fun screenToWorld(screenX: Float, screenY: Float, out: DoubleArray) =
        glView.screenToWorld(screenX, screenY, out)

    fun requestRender() = glView.requestRender()
}

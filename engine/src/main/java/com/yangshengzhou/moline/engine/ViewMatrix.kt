package com.yangshengzhou.moline.engine

import android.graphics.Canvas
import com.yangshengzhou.moline.core.BoundingBox
import kotlin.math.abs

/**
 * 世界坐标 <-> 屏幕坐标的仿射变换：scale + translation。
 * 仅支持平移与缩放（不支持旋转）：看图场景保持图纸方向恒定，操作可预期。
 * Y 轴翻转内建（世界坐标 Y 向上，屏幕 Y 向下）。
 */
class ViewMatrix(
    @Volatile var viewWidth: Float = 0f,
    @Volatile var viewHeight: Float = 0f,
    @Volatile var scale: Float = 1f,
    @Volatile var translateX: Float = 0f,
    @Volatile var translateY: Float = 0f,
) {
    /** 适应屏幕时记录的基准 scale，作为缩放上下限的锚点（未适配前默认 1）。 */
    @Volatile var baseScale = 1f

    val minScale: Float get() = baseScale * MIN_ZOOM
    val maxScale: Float get() = baseScale * MAX_ZOOM

    fun screenToWorld(screenX: Float, screenY: Float, out: FloatArray): FloatArray {
        out[0] = (screenX - translateX) / scale
        out[1] = -(screenY - translateY) / scale
        return out
    }

    fun worldToScreen(worldX: Float, worldY: Float, out: FloatArray) {
        out[0] = worldX * scale + translateX
        out[1] = -worldY * scale + translateY
    }

    fun applyTo(canvas: Canvas) {
        canvas.translate(translateX, translateY)
        canvas.scale(scale, scale)
        canvas.scale(1f, -1f)
    }

    /** 绕屏幕锚点缩放，保持锚点世界坐标位置不变。 */
    fun scaleAround(factor: Float, focusX: Float, focusY: Float) {
        val oldScale = scale
        val newScale = (oldScale * factor).coerceIn(minScale, maxScale)
        if (abs(newScale - oldScale) < 1e-6f) return
        // 局部数组：scratchA 会被渲染线程 visibleWorldRect 使用，UI 线程不能共用
        val world = screenToWorld(focusX, focusY, FloatArray(2))
        scale = newScale
        translateX = focusX - world[0] * newScale
        translateY = focusY + world[1] * newScale
    }

    fun pan(dx: Float, dy: Float) {
        translateX += dx
        translateY += dy
    }

    /** 按包围盒适配到视图（同时更新视图尺寸）。 */
    fun fitToView(bounds: BoundingBox, viewWidth: Float, viewHeight: Float) {
        this.viewWidth = viewWidth
        this.viewHeight = viewHeight
        fitBounds(bounds.minX, bounds.minY, bounds.maxX, bounds.maxY)
    }

    /** 在适配基准上下按宽倍率区间缩放（MIN_ZOOM/MAX_ZOOM 相对 fitScale，各图纸均可深度缩放）。 */
    private fun fitBounds(minX: Float, minY: Float, maxX: Float, maxY: Float) {
        val w = maxX - minX
        val h = maxY - minY
        if (!w.isFinite() || !h.isFinite() || !viewWidth.isFinite() || !viewHeight.isFinite()) return
        if (w <= 0f || h <= 0f || viewWidth <= 0f || viewHeight <= 0f) return
        val fit = minOf(viewWidth / w, viewHeight / h) * 0.9f
        if (!fit.isFinite() || fit <= 0f) return
        scale = fit
        baseScale = scale
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        // 让包围盒中心 (cx, cy) 对准视图中心 (viewWidth/2, viewHeight/2)
        translateX = viewWidth / 2f - cx * scale
        translateY = viewHeight / 2f + cy * scale
    }

    /** 当前屏幕可视区域的世界坐标包围盒（复用内部 scratch，渲染线程单线程调用）。 */
    fun visibleWorldRect(): FloatArray {
        val tl = screenToWorld(0f, 0f, scratchA)
        val br = screenToWorld(viewWidth, viewHeight, scratchB)
        rectScratch[0] = minOf(tl[0], br[0])
        rectScratch[1] = minOf(tl[1], br[1])
        rectScratch[2] = maxOf(tl[0], br[0])
        rectScratch[3] = maxOf(tl[1], br[1])
        return rectScratch
    }

    /** 当前视图中心的世界坐标（写出 [cx, cy]）。 */
    fun centerWorld(out: FloatArray): FloatArray {
        out[0] = (viewWidth / 2f - translateX) / scale
        out[1] = -(viewHeight / 2f - translateY) / scale
        return out
    }

    /** 恢复查看位置：把世界点 (cx, cy) 对准视图中心、缩放设为 scale（baseScale 仍为 fit 基准）。 */
    fun restoreCenter(cx: Float, cy: Float, scale: Float) {
        if (viewWidth <= 0f || viewHeight <= 0f) return
        if (!cx.isFinite() || !cy.isFinite() || !scale.isFinite() || scale <= 0f) return
        this.scale = scale.coerceIn(minScale, maxScale)
        translateX = viewWidth / 2f - cx * this.scale
        translateY = viewHeight / 2f + cy * this.scale
    }

    fun copy(
        viewWidth: Float = this.viewWidth,
        viewHeight: Float = this.viewHeight,
        scale: Float = this.scale,
        translateX: Float = this.translateX,
        translateY: Float = this.translateY,
    ) = ViewMatrix(viewWidth, viewHeight, scale, translateX, translateY).apply {
        baseScale = this@ViewMatrix.baseScale
    }

    private val scratchA = FloatArray(2)
    private val scratchB = FloatArray(2)
    private val rectScratch = FloatArray(4)

    companion object {
        /** 适应屏幕时的基准 scale；缩放上下限按此基准的宽倍率计算，实现近乎无限的放大与缩小。 */
        const val MIN_ZOOM = 1e-4f
        const val MAX_ZOOM = 1e4f
    }
}

package com.yangshengzhou.moline.engine

import android.graphics.Canvas
import com.yangshengzhou.moline.core.BoundingBox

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

    /** 按包围盒适配到视图（同时更新视图尺寸）。 */
    fun fitToView(bounds: BoundingBox, viewWidth: Float, viewHeight: Float) {
        this.viewWidth = viewWidth
        this.viewHeight = viewHeight
        fitBounds(bounds.minX, bounds.minY, bounds.maxX, bounds.maxY)
    }

    /** 按包围盒等比适配：缩放留 10% 余量，包围盒中心对准视图中心。 */
    private fun fitBounds(minX: Float, minY: Float, maxX: Float, maxY: Float) {
        val w = maxX - minX
        val h = maxY - minY
        if (!w.isFinite() || !h.isFinite() || !viewWidth.isFinite() || !viewHeight.isFinite()) return
        if (w <= 0f || h <= 0f || viewWidth <= 0f || viewHeight <= 0f) return
        val fit = minOf(viewWidth / w, viewHeight / h) * 0.9f
        if (!fit.isFinite() || fit <= 0f) return
        scale = fit
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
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

    fun copy(
        viewWidth: Float = this.viewWidth,
        viewHeight: Float = this.viewHeight,
        scale: Float = this.scale,
        translateX: Float = this.translateX,
        translateY: Float = this.translateY,
    ) = ViewMatrix(viewWidth, viewHeight, scale, translateX, translateY)

    private val scratchA = FloatArray(2)
    private val scratchB = FloatArray(2)
    private val rectScratch = FloatArray(4)
}

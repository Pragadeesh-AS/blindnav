package com.blindnavai.app.ml

import kotlin.math.min

data class CanvasBoxRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

/**
 * Maps normalized [0..1] detection coordinates from an upright image of size
 * (sourceWidth, sourceHeight) onto a FIT_CENTER PreviewView canvas of size
 * (canvasWidth, canvasHeight).
 */
object OverlayCoordinateMapper {
    fun mapNormalizedBoxToFitCenterCanvas(
        box: NormalizedBox,
        sourceWidth: Int,
        sourceHeight: Int,
        canvasWidth: Float,
        canvasHeight: Float,
        fillCenter: Boolean = false
    ): CanvasBoxRect {
        if (canvasWidth <= 0f || canvasHeight <= 0f) {
            return CanvasBoxRect(0f, 0f, 0f, 0f)
        }
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return CanvasBoxRect(
                left = box.left * canvasWidth,
                top = box.top * canvasHeight,
                right = box.right * canvasWidth,
                bottom = box.bottom * canvasHeight
            )
        }

        val widthScale = canvasWidth / sourceWidth
        val heightScale = canvasHeight / sourceHeight
        val scale = if (fillCenter) maxOf(widthScale, heightScale) else min(widthScale, heightScale)
        val drawnWidth = sourceWidth * scale
        val drawnHeight = sourceHeight * scale
        val offsetX = (canvasWidth - drawnWidth) / 2f
        val offsetY = (canvasHeight - drawnHeight) / 2f

        return CanvasBoxRect(
            left = offsetX + (box.left * drawnWidth),
            top = offsetY + (box.top * drawnHeight),
            right = offsetX + (box.right * drawnWidth),
            bottom = offsetY + (box.bottom * drawnHeight)
        )
    }
}

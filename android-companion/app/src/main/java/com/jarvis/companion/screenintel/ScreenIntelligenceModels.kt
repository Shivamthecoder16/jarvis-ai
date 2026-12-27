package com.jarvis.companion.screenintel

/**
 * Pure Kotlin models and geometry math for Screen Intelligence selection (circle, rectangle, freeform).
 * Fully unit-testable on the JVM without Android framework classes.
 */
enum class SelectionMode(val label: String) {
    RECTANGLE("Rectangle"),
    CIRCLE("Circle"),
    FREEFORM("Freeform")
}

data class ScreenPoint(val x: Float, val y: Float)

data class CropBounds(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

object SelectionMath {

    /**
     * Converts drawn screen points into safe clamped pixel bounds on the captured Bitmap.
     * Returns null if the selection is too small (e.g., an accidental tap).
     */
    fun computeCropBounds(
        points: List<ScreenPoint>,
        viewWidth: Float,
        viewHeight: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
        minSelectionPx: Int = 24
    ): CropBounds? {
        if (points.size < 2 || viewWidth <= 0f || viewHeight <= 0f || bitmapWidth <= 0 || bitmapHeight <= 0) {
            return null
        }
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        val scaleX = bitmapWidth.toFloat() / viewWidth
        val scaleY = bitmapHeight.toFloat() / viewHeight

        val left = (minX * scaleX).toInt().coerceIn(0, bitmapWidth - 1)
        val top = (minY * scaleY).toInt().coerceIn(0, bitmapHeight - 1)
        val right = (maxX * scaleX).toInt().coerceIn(left + 1, bitmapWidth)
        val bottom = (maxY * scaleY).toInt().coerceIn(top + 1, bitmapHeight)

        val w = right - left
        val h = bottom - top
        if (w < minSelectionPx || h < minSelectionPx) return null
        return CropBounds(left = left, top = top, width = w, height = h)
    }
}

package artemiev.ocrmc.ocr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Capture guide: a square centered in the preview, drawn as four corner
 * brackets. The user aligns the matrix with it before tapping to capture.
 * Purely visual - it never intercepts touches.
 */
class AlignmentFrameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val cornerLength = dp(30f)
    private val frameFraction = 0.78f

    // Dark under-stroke keeps the white corners visible on bright pages.
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(6f)
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(110, 0, 0, 0)
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.5f)
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height) * frameFraction
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val right = left + size
        val bottom = top + size

        // Two passes: shadow first, then the white corners on top.
        for (paint in listOf(shadowPaint, cornerPaint)) {
            drawCorner(canvas, paint, left, top, 1f, 1f)
            drawCorner(canvas, paint, right, top, -1f, 1f)
            drawCorner(canvas, paint, left, bottom, 1f, -1f)
            drawCorner(canvas, paint, right, bottom, -1f, -1f)
        }
    }

    private fun drawCorner(
        canvas: Canvas, paint: Paint, x: Float, y: Float, dx: Float, dy: Float
    ) {
        canvas.drawLine(x, y, x + cornerLength * dx, y, paint)
        canvas.drawLine(x, y, x, y + cornerLength * dy, paint)
    }

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density
}

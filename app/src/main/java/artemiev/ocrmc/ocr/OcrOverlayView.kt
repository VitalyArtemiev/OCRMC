package artemiev.ocrmc.ocr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import artemiev.ocrmc.R
import artemiev.ocrmc.ocr.detection.Detection
import artemiev.ocrmc.ocr.engine.OcrBlock

/**
 * Draws recognized [OcrBlock]s on top of the camera preview and answers
 * "which block is under this touch point?".
 *
 * Blocks are held in upright image coordinates and mapped to view coordinates
 * with a center-crop transform that mirrors PreviewView's default FILL_CENTER
 * scale type. The same transform is used for drawing and for hit-testing, so
 * the highlighted box is exactly the region a tap selects.
 */
class OcrOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var blocks: List<OcrBlock> = emptyList()
    private var detections: List<Detection> = emptyList()
    private var imageWidth = 0
    private var imageHeight = 0

    private val ocrBoxPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.argb(200, 0, 230, 118)
    }

    // YOLO element boxes with their class numbers on top.
    private val detectionPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = ContextCompat.getColor(context, R.color.colorAccent)
    }
    private val detectionTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * resources.displayMetrics.density
        isFakeBoldText = true
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    /**
     * Replaces the displayed blocks and detections. [imageWidth]/[imageHeight]
     * are the dimensions of the upright image the boxes belong to.
     */
    fun update(
        blocks: List<OcrBlock>,
        detections: List<Detection>,
        imageWidth: Int,
        imageHeight: Int
    ) {
        this.blocks = blocks
        this.detections = detections
        this.imageWidth = imageWidth
        this.imageHeight = imageHeight
        invalidate()
    }

    /**
     * Returns the block containing the given view coordinate, or null.
     */
    fun blockAt(viewX: Float, viewY: Float): OcrBlock? {
        val point = toImagePoint(viewX, viewY) ?: return null
        return blocks.firstOrNull { it.boundingBox.contains(point.first, point.second) }
    }

    /** Converts a view coordinate to upright image coordinates, or null. */
    fun toImagePoint(viewX: Float, viewY: Float): Pair<Int, Int>? {
        val scale = scale() ?: return null
        return ((viewX - dx(scale)) / scale).toInt() to
            ((viewY - dy(scale)) / scale).toInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val scale = scale() ?: return
        val dx = dx(scale)
        val dy = dy(scale)

        for (block in blocks) {
            canvas.drawRect(
                RectF(
                    block.boundingBox.left * scale + dx,
                    block.boundingBox.top * scale + dy,
                    block.boundingBox.right * scale + dx,
                    block.boundingBox.bottom * scale + dy
                ),
                ocrBoxPaint
            )
        }

        // Model detections: matrix containers get a heavier stroke, every box
        // carries its class number just above it.
        for (detection in detections) {
            val box = detection.boundingBox
            val rect = RectF(
                box.left * scale + dx, box.top * scale + dy,
                box.right * scale + dx, box.bottom * scale + dy
            )
            detectionPaint.strokeWidth = if (detection.element.isMatrix) 6f else 3f
            canvas.drawRect(rect, detectionPaint)
            canvas.drawText(
                detection.element.ordinal.toString(),
                rect.left,
                maxOf(rect.top - 6f, detectionTextPaint.textSize),
                detectionTextPaint
            )
        }
    }

    // Center-crop (FILL_CENTER): scale so the image covers the view, then
    // center it, cropping the overflow on one axis.
    private fun scale(): Float? {
        if (imageWidth == 0 || imageHeight == 0 || width == 0 || height == 0)
            return null
        return maxOf(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
    }

    private fun dx(scale: Float) = (width - imageWidth * scale) / 2f

    private fun dy(scale: Float) = (height - imageHeight * scale) / 2f
}

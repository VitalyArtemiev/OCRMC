package artemiev.ocrmc.ocr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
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
    private var imageWidth = 0
    private var imageHeight = 0

    private val boxPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.argb(200, 0, 230, 118)
    }

    /**
     * Replaces the displayed blocks. [imageWidth]/[imageHeight] are the
     * dimensions of the upright image the boxes belong to.
     */
    fun update(blocks: List<OcrBlock>, imageWidth: Int, imageHeight: Int) {
        this.blocks = blocks
        this.imageWidth = imageWidth
        this.imageHeight = imageHeight
        invalidate()
    }

    /**
     * Returns the block containing the given view coordinate, or null.
     */
    fun blockAt(viewX: Float, viewY: Float): OcrBlock? {
        val scale = scale() ?: return null
        val imageX = ((viewX - dx(scale)) / scale).toInt()
        val imageY = ((viewY - dy(scale)) / scale).toInt()
        return blocks.firstOrNull { it.boundingBox.contains(imageX, imageY) }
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
                boxPaint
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

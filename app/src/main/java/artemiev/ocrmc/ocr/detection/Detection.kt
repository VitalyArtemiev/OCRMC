package artemiev.ocrmc.ocr.detection

import android.graphics.Rect

/** One detected matrix element, with its box in upright image coordinates. */
data class Detection(
    val boundingBox: Rect,
    val element: MatrixElement,
    val score: Float
)

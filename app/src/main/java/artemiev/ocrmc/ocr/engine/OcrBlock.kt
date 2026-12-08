package artemiev.ocrmc.ocr.engine

import android.graphics.Rect

/**
 * One recognized text region, in upright image coordinates.
 *
 * This is the seam between the camera/overlay UI and the recognition engine:
 * [MlKitOcrEngine] produces these today, and the custom matrix detector
 * (Matrix-ML-OCR) can produce the same shape later without touching the UI.
 */
data class OcrBlock(
    val text: String,
    val boundingBox: Rect
)

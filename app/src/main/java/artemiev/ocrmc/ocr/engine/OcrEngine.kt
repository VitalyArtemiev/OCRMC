package artemiev.ocrmc.ocr.engine

import android.graphics.Bitmap

/**
 * Recognizes text regions in a camera frame.
 *
 * The camera layer only talks to this interface, so the engine can be swapped
 * without touching [artemiev.ocrmc.ocr.OCRActivity] or [artemiev.ocrmc.ocr.OcrOverlayView]:
 *  - today: [MlKitOcrEngine] (ML Kit on-device text recognition)
 *  - later: a TFLite/LiteRT detector built from the Matrix-ML-OCR YOLO model
 *
 * [rotationDegrees] is the clockwise rotation to apply to [bitmap] to make it
 * upright. Implementations must report [OcrBlock.boundingBox] in the upright
 * (rotated) coordinate space, which is what the overlay and tap hit-testing
 * expect.
 */
interface OcrEngine {
    fun recognize(bitmap: Bitmap, rotationDegrees: Int, onResult: (List<OcrBlock>) -> Unit)

    fun close()
}

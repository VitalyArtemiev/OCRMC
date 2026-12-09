package artemiev.ocrmc.ocr.detection

import android.graphics.Bitmap

/**
 * Detects matrix elements (matrices, separator lines, integer and fraction
 * members) on camera frames - the detection counterpart of the OCR engine
 * seam in ocr/engine, so the model can be swapped without touching the
 * camera layer.
 */
interface MatrixDetector {

    /**
     * Runs detection on a frame. The callback receives element boxes in the
     * upright (rotated) image space; it is invoked on the calling thread.
     */
    fun detect(bitmap: Bitmap, rotationDegrees: Int, onResult: (List<Detection>) -> Unit)

    fun close()
}

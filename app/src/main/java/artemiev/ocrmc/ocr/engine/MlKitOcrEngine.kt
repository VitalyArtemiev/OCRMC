package artemiev.ocrmc.ocr.engine

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * ML Kit on-device text recognition (Latin script, bundled model).
 *
 * Replaces the deprecated Mobile Vision TextRecognizer. ML Kit returns
 * bounding boxes in the rotated (upright) image space, matching the
 * [OcrEngine] contract.
 */
class MlKitOcrEngine : OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun recognize(bitmap: Bitmap, rotationDegrees: Int, onResult: (List<OcrBlock>) -> Unit) {
        val image = InputImage.fromBitmap(bitmap, rotationDegrees)

        recognizer.process(image)
            .addOnSuccessListener { result ->
                onResult(result.textBlocks.map { block ->
                    OcrBlock(block.text, block.boundingBox ?: Rect())
                })
            }
            .addOnFailureListener {
                onResult(emptyList())
            }
    }

    override fun close() {
        recognizer.close()
    }
}

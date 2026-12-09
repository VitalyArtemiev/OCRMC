package artemiev.ocrmc.ocr.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Runs the YOLO26 matrix-element model through LiteRT.
 *
 * The model is expected as an Ultralytics-style TFLite export in the app
 * assets ([MODEL_FILE]): RGB input [1, size, size, 3] normalized to 0..1 and
 * an output of either [1, 4 + classes, boxes] or [1, boxes, 4 + classes] -
 * both layouts are decoded. Lock the layout and the [MatrixElement] class
 * order to the final export once the model is trained.
 */
class LiteRtMatrixDetector private constructor(
    private val interpreter: Interpreter,
    private val inputSize: Int,
    private val channelsFirst: Boolean,
    private val boxCount: Int,
    private val classCount: Int
) : MatrixDetector {

    companion object {
        private const val TAG = "LiteRtMatrixDetector"
        const val MODEL_FILE = "matrix_yolo26.tflite"
        private const val CONFIDENCE_THRESHOLD = 0.35f
        private const val IOU_THRESHOLD = 0.45f

        /** True once the model file has been added to the app's assets. */
        fun isAvailable(context: Context): Boolean =
            try {
                context.assets.open(MODEL_FILE).close()
                true
            } catch (e: IOException) {
                false
            }

        /** Loads the model from assets, or returns null when it is absent. */
        fun create(context: Context): LiteRtMatrixDetector? {
            if (!isAvailable(context)) {
                Log.i(TAG, "$MODEL_FILE not in assets - matrix detection stays off")
                return null
            }

            val bytes = context.assets.open(MODEL_FILE).use { it.readBytes() }
            val model = ByteBuffer.allocateDirect(bytes.size)
                .order(ByteOrder.nativeOrder())
                .put(bytes)

            val interpreter = Interpreter(model, Interpreter.Options().apply { numThreads = 4 })

            val inputShape = interpreter.getInputTensor(0).shape()
            val outputShape = interpreter.getOutputTensor(0).shape()
            val inputSize = if (inputShape.size == 4) inputShape[1] else 640

            // Output is either [1, 4 + classes, boxes] or [1, boxes, 4 + classes].
            val channelsFirst = outputShape[1] < outputShape[2]
            val channels = if (channelsFirst) outputShape[1] else outputShape[2]
            val boxCount = if (channelsFirst) outputShape[2] else outputShape[1]

            Log.i(TAG, "Model loaded: input $inputSize px, $boxCount boxes, ${channels - 4} classes")
            return LiteRtMatrixDetector(
                interpreter, inputSize, channelsFirst, boxCount, channels - 4
            )
        }
    }

    override fun detect(bitmap: Bitmap, rotationDegrees: Int, onResult: (List<Detection>) -> Unit) {
        val upright = if (rotationDegrees == 0) bitmap else rotate(bitmap, rotationDegrees)

        val scale = min(inputSize.toFloat() / upright.width, inputSize.toFloat() / upright.height)
        val scaledW = (upright.width * scale).toInt()
        val scaledH = (upright.height * scale).toInt()
        val padX = (inputSize - scaledW) / 2f
        val padY = (inputSize - scaledH) / 2f

        // Letterbox into a square input, Ultralytics-style gray padding.
        val letterboxed = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        letterboxed.eraseColor(Color.rgb(114, 114, 114))
        Canvas(letterboxed).drawBitmap(
            Bitmap.createScaledBitmap(upright, scaledW, scaledH, true), padX, padY, null
        )

        val pixels = IntArray(inputSize * inputSize)
        letterboxed.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)

        val input = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
            .order(ByteOrder.nativeOrder())
        val inputFloats = input.asFloatBuffer()
        for (p in pixels) {
            inputFloats.put(((p shr 16) and 0xFF) / 255f)
            inputFloats.put(((p shr 8) and 0xFF) / 255f)
            inputFloats.put((p and 0xFF) / 255f)
        }
        input.rewind()

        val channels = 4 + classCount
        val output = ByteBuffer.allocateDirect(4 * channels * boxCount)
            .order(ByteOrder.nativeOrder())
        interpreter.run(input, output)

        val raw = FloatArray(channels * boxCount)
        output.rewind()
        output.asFloatBuffer().get(raw)

        onResult(decode(raw, scale, padX, padY, upright))
    }

    /** Decodes boxes and class scores, undoing the letterbox back to image space. */
    private fun decode(
        raw: FloatArray, scale: Float, padX: Float, padY: Float, image: Bitmap
    ): List<Detection> {
        val channels = 4 + classCount

        fun at(channel: Int, box: Int): Float =
            if (channelsFirst) raw[channel * boxCount + box]
            else raw[box * channels + channel]

        val candidates = ArrayList<Detection>()
        for (box in 0 until boxCount) {
            var bestClass = -1
            var bestScore = 0f
            for (c in 0 until classCount) {
                val score = at(4 + c, box)
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            if (bestScore < CONFIDENCE_THRESHOLD)
                continue

            // Center-x/y and width/height in letterboxed pixels back to the image.
            val cx = (at(0, box) - padX) / scale
            val cy = (at(1, box) - padY) / scale
            val w = at(2, box) / scale
            val h = at(3, box) / scale

            val rect = Rect(
                (cx - w / 2f).toInt().coerceIn(0, image.width),
                (cy - h / 2f).toInt().coerceIn(0, image.height),
                (cx + w / 2f).toInt().coerceIn(0, image.width),
                (cy + h / 2f).toInt().coerceIn(0, image.height)
            )
            candidates.add(Detection(rect, MatrixElement.fromClassId(bestClass), bestScore))
        }

        return nms(candidates)
    }

    /** Per-class non-maximum suppression. */
    private fun nms(detections: List<Detection>): List<Detection> {
        val kept = ArrayList<Detection>()
        val remaining = detections.sortedByDescending { it.score }.toMutableList()
        while (remaining.isNotEmpty()) {
            val best = remaining.removeAt(0)
            kept.add(best)
            remaining.removeAll {
                it.element == best.element && iou(best.boundingBox, it.boundingBox) > IOU_THRESHOLD
            }
        }
        return kept
    }

    private fun iou(a: Rect, b: Rect): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        val intersection = max(0, right - left) * max(0, bottom - top)
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        return if (union == 0) 0f else intersection.toFloat() / union
    }

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    override fun close() {
        interpreter.close()
    }
}

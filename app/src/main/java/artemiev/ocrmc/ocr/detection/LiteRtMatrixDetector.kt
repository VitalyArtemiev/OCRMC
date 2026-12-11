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
 * Expects an Ultralytics `format="litert"` export ([MODEL_FILE]): a float
 * NCHW input of planar RGB normalized to 0..1, and one of three output
 * layouts, auto-detected from the tensor shape:
 *
 *  - [1, N, 6]           end-to-end (NMS-free) head: x1, y1, x2, y2, score, class
 *  - [1, 4 + classes, M] classic head, channels-first
 *  - [1, M, 4 + classes] classic head, boxes-first (needs NMS)
 *
 * Lock the [MatrixElement] class order to the training class list once the
 * final training metadata is available.
 */
class LiteRtMatrixDetector private constructor(
    private val interpreter: Interpreter,
    private val inputSize: Int,
    private val channelsFirst: Boolean,
    private val boxCount: Int,
    private val classCount: Int,
    private val endToEnd: Boolean
) : MatrixDetector {

    private var loggedCoordConvention = false

    @Volatile
    private var closed = false

    companion object {
        private const val TAG = "LiteRtMatrixDetector"
        const val MODEL_FILE = "yolo26n.tflite"
        private const val CONFIDENCE_THRESHOLD = 0.35f
        private const val IOU_THRESHOLD = 0.45f

        /** True once the model file is present in the app's assets. */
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

            // NCHW [1, 3, H, W] (litert export) or NHWC [1, H, W, 3] (legacy).
            val inputSize = when {
                inputShape.size == 4 && inputShape[1] == 3 -> inputShape[2]
                inputShape.size == 4 -> inputShape[1]
                else -> 640
            }

            val channelsFirst = outputShape[1] < outputShape[2]
            val channels = if (channelsFirst) outputShape[1] else outputShape[2]
            val boxCount = if (channelsFirst) outputShape[2] else outputShape[1]
            val endToEnd = channels == 6

            val classCount =
                if (endToEnd) MatrixElement.entries.size
                else channels - 4

            Log.i(
                TAG,
                "Model loaded: input ${inputShape.contentToString()}, " +
                    "output ${outputShape.contentToString()}, " +
                    (if (endToEnd) "end-to-end head" else "$classCount classes, NMS")
            )
            return LiteRtMatrixDetector(
                interpreter, inputSize, channelsFirst, boxCount, classCount, endToEnd
            )
        }
    }

    override fun detect(bitmap: Bitmap, rotationDegrees: Int, onResult: (List<Detection>) -> Unit) {
        if (closed)
            return
        val upright = if (rotationDegrees == 0) bitmap else rotate(bitmap, rotationDegrees)

        // Analyze only the center square: the user aligns the matrix with the
        // on-screen frame, and a square crop wastes none of the model input.
        val side = min(upright.width, upright.height)
        val cropLeft = (upright.width - side) / 2
        val cropTop = (upright.height - side) / 2
        val crop = Bitmap.createBitmap(upright, cropLeft, cropTop, side, side)

        val scale = inputSize.toFloat() / side
        val scaledW = (crop.width * scale).toInt()
        val scaledH = (crop.height * scale).toInt()
        val padX = (inputSize - scaledW) / 2f
        val padY = (inputSize - scaledH) / 2f

        // Letterbox into a square input, Ultralytics-style gray padding.
        val letterboxed = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        letterboxed.eraseColor(Color.rgb(114, 114, 114))
        Canvas(letterboxed).drawBitmap(
            Bitmap.createScaledBitmap(crop, scaledW, scaledH, true), padX, padY, null
        )

        val pixels = IntArray(inputSize * inputSize)
        letterboxed.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)

        // Planar CHW: one float plane per channel, normalized to 0..1.
        val input = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
            .order(ByteOrder.nativeOrder())
        val inputFloats = input.asFloatBuffer()
        for (p in pixels) inputFloats.put(((p shr 16) and 0xFF) / 255f)
        for (p in pixels) inputFloats.put(((p shr 8) and 0xFF) / 255f)
        for (p in pixels) inputFloats.put((p and 0xFF) / 255f)
        input.rewind()

        val channels = if (endToEnd) 6 else 4 + classCount
        val output = ByteBuffer.allocateDirect(4 * channels * boxCount)
            .order(ByteOrder.nativeOrder())
        interpreter.run(input, output)

        val raw = FloatArray(channels * boxCount)
        output.rewind()
        output.asFloatBuffer().get(raw)

        onResult(decode(raw, scale, padX, padY, cropLeft, cropTop, upright))
    }

    /** Decodes boxes and scores, undoing the letterbox back to image space. */
    private fun decode(
        raw: FloatArray, scale: Float, padX: Float, padY: Float,
        cropLeft: Int, cropTop: Int, image: Bitmap
    ): List<Detection> {
        if (endToEnd) {
            // Rows of x1, y1, x2, y2, score, class in letterboxed coordinates.
            val coordScale = coordinateScale { i, ch -> raw[i * 6 + ch] }
            val detections = ArrayList<Detection>()
            for (box in 0 until boxCount) {
                val base = box * 6
                val score = raw[base + 4]
                if (score < CONFIDENCE_THRESHOLD)
                    continue

                val left = (cropLeft + (raw[base] * coordScale - padX) / scale).toInt().coerceIn(0, image.width)
                val top = (cropTop + (raw[base + 1] * coordScale - padY) / scale).toInt().coerceIn(0, image.height)
                val right = (cropLeft + (raw[base + 2] * coordScale - padX) / scale).toInt().coerceIn(0, image.width)
                val bottom = (cropTop + (raw[base + 3] * coordScale - padY) / scale).toInt().coerceIn(0, image.height)
                val classId = raw[base + 5].toInt()

                detections.add(
                    Detection(Rect(left, top, right, bottom), MatrixElement.fromClassId(classId), score)
                )
            }
            return detections
        }

        val channels = 4 + classCount

        fun at(channel: Int, box: Int): Float =
            if (channelsFirst) raw[channel * boxCount + box]
            else raw[box * channels + channel]

        val coordScale = coordinateScale { i, ch -> at(ch, i) }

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

            // Center-x/y and width/height back to the full image.
            val cx = cropLeft + (at(0, box) * coordScale - padX) / scale
            val cy = cropTop + (at(1, box) * coordScale - padY) / scale
            val w = at(2, box) * coordScale / scale
            val h = at(3, box) * coordScale / scale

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

    /**
     * The litert export may emit box coordinates normalized to 0..1
     * (_NormalizeCoords) instead of input pixels; adapt to either convention
     * and log the detected one once.
     */
    private inline fun coordinateScale(at: (Int, Int) -> Float): Float {
        var maxCoord = 0f
        for (box in 0 until boxCount)
            for (ch in 0 until 4)
                maxCoord = max(maxCoord, at(box, ch))

        val coordScale = if (maxCoord <= 2f) inputSize.toFloat() else 1f
        if (!loggedCoordConvention) {
            loggedCoordConvention = true
            Log.i(TAG, "Output coords max $maxCoord -> scale factor $coordScale")
        }
        return coordScale
    }

    /** Per-class non-maximum suppression (classic heads only). */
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
        if (closed)
            return
        closed = true
        interpreter.close()
    }
}

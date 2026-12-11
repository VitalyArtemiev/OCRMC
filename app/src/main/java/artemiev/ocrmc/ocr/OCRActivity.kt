package artemiev.ocrmc.ocr

import android.Manifest
import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.ToggleButton
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import artemiev.ocrmc.R
import artemiev.ocrmc.ocr.detection.Detection
import artemiev.ocrmc.ocr.detection.LiteRtMatrixDetector
import artemiev.ocrmc.ocr.detection.MatrixReconstruction
import artemiev.ocrmc.ocr.detection.MatrixReconstructor
import artemiev.ocrmc.ocr.engine.MlKitOcrEngine
import artemiev.ocrmc.ocr.engine.OcrEngine
import com.google.android.material.snackbar.Snackbar
import java.util.concurrent.Executors

class OCRActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "OcrCaptureActivity"

        // Permission request codes need to be < 256
        private const val RC_HANDLE_CAMERA_PERM = 2

        // Constants used to pass extra data in the intent
        const val TextBlockObject = "String"
        // Flattened (row, col) pairs of cells the model could not read
        // (other_member); the grid shows them as orange zeroes until edited.
        const val PendingCells = "PendingCells"
    }

    private var camera: Camera? = null
    private lateinit var previewView: PreviewView
    private lateinit var overlay: OcrOverlayView
    private var analysis: ImageAnalysis? = null

    // Keeps analysis frames upright: Preview follows the display by itself,
    // but ImageAnalysis.targetRotation is frozen at bind time, so a device
    // flip without activity recreation would feed both engines 180°-off
    // images while the preview still looks right.
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            val rotation = previewView.display?.rotation ?: return
            analysis?.targetRotation = rotation
        }
    }

    private var loggedFrameInfo = false

    // Swappable recognition engine; ML Kit today, custom matrix model later.
    private val ocrEngine: OcrEngine = MlKitOcrEngine()
    // YOLO26 matrix-element detector; null until the model ships in assets.
    private var matrixDetector: LiteRtMatrixDetector? = null

    // Latest frame with its detections; OCR runs once at capture time.
    private class FrameSnapshot(
        val bitmap: Bitmap,
        val rotation: Int,
        val detections: List<Detection>
    )

    @Volatile
    private var latestSnapshot: FrameSnapshot? = null

    // Structure-only reconstruction of the latest frame (values come from
    // the OCR pass at capture time); drives the tap hit-test and the hint.
    @Volatile
    private var reconstruction: MatrixReconstruction? = null

    private var captureSnackbar: Snackbar? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    // Helper objects for detecting taps and pinches.
    private lateinit var gestureDetector: GestureDetector
    private lateinit var scaleGestureDetector: ScaleGestureDetector

    private lateinit var bFlash: ToggleButton
    private val ocrPrefs by lazy { getSharedPreferences("ocr", MODE_PRIVATE) }

    /**
     * Initializes the UI and the camera pipeline.
     */
    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        setContentView(R.layout.activity_ocr)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.ocrOverlay)

        matrixDetector = LiteRtMatrixDetector.create(this)

        // Flash state persists across captures; off by default on first launch.
        bFlash = findViewById(R.id.bFlash)
        bFlash.isChecked = ocrPrefs.getBoolean("flash", false)
        bFlash.setOnCheckedChangeListener { _, checked ->
            ocrPrefs.edit().putBoolean("flash", checked).apply()
            camera?.cameraControl?.enableTorch(checked)
        }

        // Check for the camera permission before accessing the camera.  If the
        // permission is not granted yet, request permission.
        val rc = ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        if (rc == PackageManager.PERMISSION_GRANTED) {
            startCameraSource()
        } else {
            requestCameraPermission()
        }

        gestureDetector = GestureDetector(this, CaptureGestureListener())
        scaleGestureDetector = ScaleGestureDetector(this, ScaleListener())

        Snackbar.make(overlay, "Align the matrix inside the frame, then tap text to capture. Pinch to zoom",
                Snackbar.LENGTH_LONG)
                .show()
    }

    /**
     * Handles the requesting of the camera permission.  This includes
     * showing a "Snackbar" message of why the permission is needed then
     * sending the request.
     */
    private fun requestCameraPermission() {
        Log.w(TAG, "Camera permission is not granted. Requesting permission")

        val permissions = arrayOf(Manifest.permission.CAMERA)

        if (!ActivityCompat.shouldShowRequestPermissionRationale(this,
                Manifest.permission.CAMERA)) {
            ActivityCompat.requestPermissions(this, permissions, RC_HANDLE_CAMERA_PERM)
            return
        }

        val listener = View.OnClickListener {
            ActivityCompat.requestPermissions(this, permissions, RC_HANDLE_CAMERA_PERM)
        }

        Snackbar.make(overlay, "Access to the camera is needed for detection",
                Snackbar.LENGTH_INDEFINITE)
                .setAction("OK", listener)
                .show()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val b = scaleGestureDetector.onTouchEvent(e)

        val c = gestureDetector.onTouchEvent(e)

        return b || c || super.onTouchEvent(e)
    }

    /**
     * Creates and starts the camera.  A high analysis resolution is requested
     * to enable the detector to recognize small text samples at long distances.
     */
    private fun startCameraSource() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()

                val preview = Preview.Builder()
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 1024),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    analyzeFrame(imageProxy)
                }
                this.analysis = analysis

                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                )

                if (bFlash.isChecked)
                    camera?.cameraControl?.enableTorch(true)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to start camera source.", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Dimensions of the frame after applying its rotation. */
    private fun uprightSize(bitmap: Bitmap, rotation: Int): Pair<Int, Int> =
        if (rotation % 180 == 0) bitmap.width to bitmap.height
        else bitmap.height to bitmap.width

    /**
     * Runs the recognition engine on a single frame and publishes the result
     * to the overlay. Called on the analysis executor.
     */
    private fun analyzeFrame(imageProxy: ImageProxy) {
        val bitmap = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        imageProxy.close()

        if (!loggedFrameInfo) {
            loggedFrameInfo = true
            Log.i(TAG, "Analysis frames ${bitmap.width}x${bitmap.height}, rotation $rotation deg")
        }

        // With the model present the per-frame loop stays YOLO-only (fast,
        // cool, uncluttered); OCR runs once when the user captures.
        val detector = matrixDetector
        if (detector != null) {
            detector.detect(bitmap, rotation) { detections ->
                latestSnapshot = FrameSnapshot(bitmap, rotation, detections)
                val structure = MatrixReconstructor.reconstruct(detections, emptyList())

                val (imageWidth, imageHeight) = uprightSize(bitmap, rotation)

                runOnUiThread {
                    val hadMatrix = reconstruction != null
                    reconstruction = structure
                    overlay.update(emptyList(), detections, imageWidth, imageHeight)
                    if (!hadMatrix && structure != null)
                        Snackbar.make(overlay, "Matrix detected - tap it to capture",
                            Snackbar.LENGTH_SHORT).show()
                }
            }
            return
        }

        // Fallback without the model: live OCR with tap-a-block capture.
        ocrEngine.recognize(bitmap, rotation) { blocks ->
            val (imageWidth, imageHeight) = uprightSize(bitmap, rotation)
            runOnUiThread {
                overlay.update(blocks, emptyList(), imageWidth, imageHeight)
            }
        }
    }

    /**
     * Callback for the result from requesting permissions.
     *
     * If the permission is granted, the camera is started; otherwise the user
     * is informed and the activity exits.
     */
    override fun onRequestPermissionsResult(requestCode: Int,
                                           permissions: Array<out String>,
                                           grantResults: IntArray) {
        if (requestCode != RC_HANDLE_CAMERA_PERM) {
            Log.d(TAG, "Got unexpected permission result: $requestCode")
            super.onRequestPermissionsResult(requestCode, permissions, grantResults)
            return
        }

        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            Log.d(TAG, "Camera permission granted - initialize the camera source")
            startCameraSource()
            return
        }

        Log.e(TAG, "Permission not granted: results len = ${grantResults.size}" +
                " Result code = ${if (grantResults.isNotEmpty()) grantResults[0] else "(empty)"}")

        val listener = DialogInterface.OnClickListener { _, _ -> finish() }

        val builder = AlertDialog.Builder(this)
        builder.setTitle("Camera permission required")
                .setMessage("Matrix capture needs the camera. The app will now exit.")
                .setPositiveButton("OK", listener)
                .show()
    }

    /**
     * onTap is called to capture the first OcrBlock under the tap location and
     * return it to the initializing activity.
     *
     * @param rawX - the raw position of the tap
     * @param rawY - the raw position of the tap.
     * @return true if the activity is ending.
     */
    private fun onTap(rawX: Float, rawY: Float): Boolean {
        val location = IntArray(2)
        overlay.getLocationOnScreen(location)

        // Tapping inside a detected matrix container captures it; OCR runs
        // once on the frozen frame to read the values.
        reconstruction?.let { (_, container) ->
            val point = overlay.toImagePoint(rawX - location[0], rawY - location[1])
            if (point != null && container.contains(point.first, point.second)) {
                captureMatrix()
                return true
            }
        }

        val block = overlay.blockAt(rawX - location[0], rawY - location[1])
        if (block != null) {
            val data = Intent()
            data.putExtra(TextBlockObject, block.text)
            setResult(Activity.RESULT_OK, data)
            finish()
            return true
        }

        Log.d(TAG, "no text detected")
        return false
    }

    /**
     * Runs OCR once on the latest frame and returns the reconstructed matrix.
     * Recognition is deferred to capture time to keep the per-frame loop
     * YOLO-only and the preview free of OCR clutter.
     */
    private fun captureMatrix() {
        val snapshot = latestSnapshot ?: return
        if (captureSnackbar != null)
            return

        captureSnackbar = Snackbar.make(overlay, "Recognizing matrix…", Snackbar.LENGTH_INDEFINITE)
            .also { it.show() }

        ocrEngine.recognize(snapshot.bitmap, snapshot.rotation) { blocks ->
            runOnUiThread {
                val result = MatrixReconstructor.reconstruct(snapshot.detections, blocks)
                captureSnackbar?.dismiss()
                captureSnackbar = null

                if (result == null) {
                    Snackbar.make(overlay, "Could not read the matrix - try again",
                        Snackbar.LENGTH_SHORT).show()
                    return@runOnUiThread
                }

                val data = Intent()
                data.putExtra(TextBlockObject, result.matrix.toMatrixText())
                data.putExtra(
                    PendingCells,
                    result.matrix.pendingCells()
                        .flatMap { listOf(it.first, it.second) }.toIntArray()
                )
                setResult(Activity.RESULT_OK, data)
                finish()
            }
        }
    }

    private inner class CaptureGestureListener : GestureDetector.SimpleOnGestureListener() {

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            return onTap(e.rawX, e.rawY) || super.onSingleTapConfirmed(e)
        }
    }

    private inner class ScaleListener : ScaleGestureDetector.OnScaleGestureListener {

        /**
         * Responds to scaling events for a gesture in progress.
         * Reported by pointer motion.
         */
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            return false
        }

        /**
         * Responds to the beginning of a scaling gesture. Reported by
         * new pointers going down.
         */
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            return true
        }

        /**
         * Responds to the end of a scale gesture. Reported by existing
         * pointers going up.
         */
        override fun onScaleEnd(detector: ScaleGestureDetector) {
            val zoomState = camera?.cameraInfo?.zoomState?.value ?: return
            val newZoom = (zoomState.zoomRatio * detector.scaleFactor)
                .coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
            camera?.cameraControl?.setZoomRatio(newZoom)
        }
    }

    override fun onStart() {
        super.onStart()
        (getSystemService(DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, null)
    }

    override fun onStop() {
        super.onStop()
        (getSystemService(DISPLAY_SERVICE) as DisplayManager)
            .unregisterDisplayListener(displayListener)
    }

    override fun onDestroy() {
        super.onDestroy()
        // Stop feeding frames, then close the detector ON the analysis thread:
        // freeing the interpreter while a run() is in flight segfaults in
        // LiteRT's native layer.
        analysis?.clearAnalyzer()
        latestSnapshot = null
        analysisExecutor.execute {
            matrixDetector?.close()
            matrixDetector = null
        }
        analysisExecutor.shutdown()
        ocrEngine.close()
    }
}

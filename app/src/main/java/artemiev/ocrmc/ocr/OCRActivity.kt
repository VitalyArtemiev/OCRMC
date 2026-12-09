package artemiev.ocrmc.ocr

import android.Manifest
import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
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
import artemiev.ocrmc.ocr.detection.LiteRtMatrixDetector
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
        const val AutoFocus = "AutoFocus"
        const val UseFlash = "UseFlash"
        const val TextBlockObject = "String"
    }

    private var camera: Camera? = null
    private lateinit var previewView: PreviewView
    private lateinit var overlay: OcrOverlayView

    // Swappable recognition engine; ML Kit today, custom matrix model later.
    private val ocrEngine: OcrEngine = MlKitOcrEngine()
    // YOLO26 matrix-element detector; null until the model ships in assets.
    private var matrixDetector: LiteRtMatrixDetector? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    // Helper objects for detecting taps and pinches.
    private lateinit var gestureDetector: GestureDetector
    private lateinit var scaleGestureDetector: ScaleGestureDetector

    private var useFlash = false

    /**
     * Initializes the UI and the camera pipeline.
     */
    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        setContentView(R.layout.activity_ocr)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.ocrOverlay)

        matrixDetector = LiteRtMatrixDetector.create(this)

        // read parameters from the intent used to launch the activity.
        useFlash = intent.getBooleanExtra(UseFlash, false)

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

                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                )

                if (useFlash)
                    camera?.cameraControl?.enableTorch(true)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to start camera source.", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /**
     * Runs the recognition engine on a single frame and publishes the result
     * to the overlay. Called on the analysis executor.
     */
    private fun analyzeFrame(imageProxy: ImageProxy) {
        val bitmap = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        imageProxy.close()

        // Exercises the full YOLO26 pipeline (load, letterbox, inference,
        // decode, NMS) whenever the model is present; detections feed the
        // overlay once MatrixReconstructor is implemented.
        matrixDetector?.detect(bitmap, rotation) { detections ->
            Log.d(TAG, "Matrix model detected ${detections.size} elements")
        }

        ocrEngine.recognize(bitmap, rotation) { blocks ->
            // The engine reports boxes in the upright (rotated) image space.
            val imageWidth = if (rotation % 180 == 0) bitmap.width else bitmap.height
            val imageHeight = if (rotation % 180 == 0) bitmap.height else bitmap.width

            runOnUiThread {
                overlay.update(blocks, imageWidth, imageHeight)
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
        builder.setTitle("Multitracker sample")
                .setMessage("This application cannot run because it does not have the camera permission.  The application will now exit.")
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

    override fun onDestroy() {
        super.onDestroy()
        ocrEngine.close()
        matrixDetector?.close()
        analysisExecutor.shutdown()
    }
}

package com.imgtopdf.scanner.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.imgtopdf.scanner.data.DocumentSession
import com.imgtopdf.scanner.data.PageStore
import com.imgtopdf.scanner.databinding.ActivityCameraBinding
import com.imgtopdf.scanner.imaging.DocProcessor
import com.imgtopdf.scanner.imaging.Quad
import com.imgtopdf.scanner.imaging.QuadDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.max

class CameraActivity : AppCompatActivity() {

    private lateinit var b: ActivityCameraBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var analysisExecutor: ExecutorService
    private var autoCapture = false
    private var flashMode = ImageCapture.FLASH_MODE_OFF
    private var capturing = false
    private var lastAnalysis = 0L
    private var stableFrames = 0
    private var missFrames = 0
    private var lastViewQuad: FloatArray? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else {
            Toast.makeText(this, "Camera permission is needed to scan", Toast.LENGTH_LONG).show(); finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCameraBinding.inflate(layoutInflater)
        setContentView(b.root)
        analysisExecutor = Executors.newSingleThreadExecutor()

        b.btnClose.setOnClickListener { finish() }
        b.btnDone.setOnClickListener { goHome() }
        b.btnShutter.setOnClickListener { capture() }
        b.btnAuto.setOnClickListener {
            autoCapture = !autoCapture
            b.btnAuto.text = if (autoCapture) "Auto: On" else "Auto: Off"
            stableFrames = 0
        }
        b.btnFlash.setOnClickListener {
            flashMode = when (flashMode) {
                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            imageCapture?.flashMode = flashMode
            b.btnFlash.text = when (flashMode) {
                ImageCapture.FLASH_MODE_AUTO -> "Flash: Auto"
                ImageCapture.FLASH_MODE_ON -> "Flash: On"
                else -> "Flash: Off"
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else permission.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() {
        super.onResume()
        capturing = false
        stableFrames = 0
        b.busy.visibility = View.GONE
        val n = DocumentSession.pages.size
        b.pageCount.text = if (n == 1) "1 page" else "$n pages"
        b.btnDone.visibility = if (n > 0) View.VISIBLE else View.INVISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
    }

    private fun goHome() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val ratio = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
            val preview = Preview.Builder().setResolutionSelector(ratio).build()
                .also { it.setSurfaceProvider(b.preview.surfaceProvider) }
            imageCapture = ImageCapture.Builder()
                .setResolutionSelector(ratio)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setFlashMode(flashMode)
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor, ::analyze)
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
            } catch (e: Exception) {
                Toast.makeText(this, "Camera error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Runs on the analysis thread: detect the page in the luminance plane. */
    private fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalysis < 90 || capturing) return
            lastAnalysis = now
            var gray = yPlane(image)
            when (image.imageInfo.rotationDegrees) {
                90 -> Core.rotate(gray, gray, Core.ROTATE_90_CLOCKWISE)
                180 -> Core.rotate(gray, gray, Core.ROTATE_180)
                270 -> Core.rotate(gray, gray, Core.ROTATE_90_COUNTERCLOCKWISE)
            }
            val quad = QuadDetector.detect(gray, 0.15)
            val small = Mat()
            val s = 480.0 / max(gray.cols(), gray.rows())
            Imgproc.resize(gray, small, Size(), s, s, Imgproc.INTER_AREA)
            val sharp = DocProcessor.laplacianVariance(small)
            val w = gray.cols(); val h = gray.rows()
            small.release(); gray.release()
            runOnUiThread { onFrame(quad, w, h, sharp) }
        } catch (_: Exception) {
        } finally {
            image.close()
        }
    }

    private fun yPlane(image: ImageProxy): Mat {
        val plane = image.planes[0]
        val w = image.width; val h = image.height
        val buf = plane.buffer
        val rs = plane.rowStride
        val bytes = ByteArray(w * h)
        if (rs == w) { buf.rewind(); buf.get(bytes, 0, w * h) }
        else for (r in 0 until h) { buf.position(r * rs); buf.get(bytes, r * w, w) }
        val m = Mat(h, w, CvType.CV_8UC1)
        m.put(0, 0, bytes)
        return m
    }

    private fun onFrame(quad: FloatArray?, w: Int, h: Int, sharpness: Double) {
        if (capturing || isFinishing) return
        if (quad == null) {
            missFrames++
            if (missFrames > 4) {
                b.overlay.setQuad(null, DocOverlayView.State.DETECTED)
                stableFrames = 0; lastViewQuad = null
                b.hint.text = "Point the camera at a document"
            }
            return
        }
        missFrames = 0
        val vw = b.preview.width.toFloat(); val vh = b.preview.height.toFloat()
        val s = max(vw / w, vh / h)
        val dx = (vw - w * s) / 2; val dy = (vh - h * s) / 2
        val vq = FloatArray(8) { i -> if (i % 2 == 0) quad[i] * s + dx else quad[i] * s + dy }

        val diag = hypot(vw, vh)
        val prev = lastViewQuad
        stableFrames = if (prev != null && Quad.maxCornerDistance(prev, vq) < diag * 0.02f) stableFrames + 1 else 0
        lastViewQuad = vq

        val blurry = sharpness < BLUR_LIVE_THRESHOLD
        val state = when {
            blurry -> DocOverlayView.State.BLURRY
            stableFrames >= 6 -> DocOverlayView.State.READY
            else -> DocOverlayView.State.DETECTED
        }
        b.hint.text = when (state) {
            DocOverlayView.State.BLURRY -> "Hold steady – image looks blurry"
            DocOverlayView.State.READY -> if (autoCapture) "Hold still… capturing" else "Ready – tap to capture"
            DocOverlayView.State.DETECTED -> "Document detected – hold steady"
        }
        b.overlay.setQuad(vq, state)
        if (autoCapture && state == DocOverlayView.State.READY && stableFrames >= 10) capture()
    }

    private fun capture() {
        val ic = imageCapture ?: return
        if (capturing) return
        capturing = true
        b.busyText.text = "Capturing…"
        b.busy.visibility = View.VISIBLE
        val file = File(cacheDir, "cap_${System.currentTimeMillis()}.jpg")
        ic.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    b.busyText.text = "Detecting page edges…"
                    lifecycleScope.launch {
                        try {
                            val page = withContext(Dispatchers.Default) { PageStore.createDraft(this@CameraActivity, Uri.fromFile(file)) }
                            file.delete()
                            startActivity(CropActivity.intent(this@CameraActivity, page.id, fromCamera = true))
                        } catch (e: Exception) {
                            Toast.makeText(this@CameraActivity, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
                            capturing = false
                            b.busy.visibility = View.GONE
                        }
                    }
                }

                override fun onError(exc: ImageCaptureException) {
                    Toast.makeText(this@CameraActivity, "Capture failed: ${exc.message}", Toast.LENGTH_LONG).show()
                    capturing = false
                    b.busy.visibility = View.GONE
                }
            })
    }

    companion object {
        /** Laplacian variance on the 480px preview frame below which we warn about blur. */
        const val BLUR_LIVE_THRESHOLD = 45.0
    }
}

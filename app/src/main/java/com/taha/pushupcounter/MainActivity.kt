package com.taha.pushupcounter

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Button
import android.widget.LinearLayout
import android.graphics.Color
import android.graphics.Typeface
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.MediaImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.concurrent.Executors
import kotlin.math.acos
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var countText: TextView
    private lateinit var stateText: TextView
    private lateinit var landmarker: PoseLandmarker
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var reps = 0
    private var isDown = false
    private var paused = false
    private var lastAccepted = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 15, 25)
        window.navigationBarColor = Color.rgb(10, 15, 25)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 14)
            setBackgroundColor(Color.rgb(10, 15, 25))
        }
        val heading = TextView(this).apply {
            text = "شمارنده شنا"
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            textAlignment = TextView.TEXT_ALIGNMENT_CENTER
        }
        countText = TextView(this).apply {
            text = "۰"
            textSize = 66f
            setTextColor(Color.rgb(70, 220, 150))
            typeface = Typeface.DEFAULT_BOLD
            textAlignment = TextView.TEXT_ALIGNMENT_CENTER
        }
        stateText = TextView(this).apply {
            text = "گوشی را روبه‌روی بدن و کمی بالاتر از سطح زمین بگذار"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            textAlignment = TextView.TEXT_ALIGNMENT_CENTER
        }
        preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pause = Button(this).apply {
            text = "توقف / ادامه"
            setOnClickListener {
                paused = !paused
                stateText.text = if (paused) "شمارش متوقف است" else "آماده شمارش؛ پایین برو و بالا بیا"
            }
        }
        val reset = Button(this).apply {
            text = "شروع مجدد"
            setOnClickListener {
                reps = 0
                isDown = false
                countText.text = "۰"
                stateText.text = "آماده شمارش؛ پایین برو و بالا بیا"
            }
        }
        controls.addView(pause, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(reset, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(heading)
        root.addView(countText)
        root.addView(stateText)
        root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = 12; bottomMargin = 10 })
        root.addView(controls)
        setContentView(root)

        try {
            val base = BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build()
            landmarker = PoseLandmarker.createFromOptions(this, PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumPoses(1)
                .setMinPoseDetectionConfidence(0.35f)
                .setMinPosePresenceConfidence(0.35f)
                .setMinTrackingConfidence(0.35f)
                .setResultListener { result, _ -> runOnUiThread { processPose(result) } }
                .setErrorListener { error -> runOnUiThread { stateText.text = "خطای تشخیص: ${error.message}" } }
                .build())
        } catch (e: Exception) {
            stateText.text = "خطا در بارگذاری مدل: ${e.message}"
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 41)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val previewUseCase = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { image ->
                if (!paused && ::landmarker.isInitialized) {
                    val mediaImage = image.image
                    if (mediaImage != null) {
                        try {
                            val mpImage = MediaImageBuilder(mediaImage).build()
                            landmarker.detectAsync(
                                mpImage,
                                com.google.mediapipe.tasks.vision.core.ImageProcessingOptions.builder()
                                    .setRotationDegrees(image.imageInfo.rotationDegrees).build(),
                                SystemClock.uptimeMillis()
                            )
                        } catch (_: Exception) { }
                    }
                }
                image.close()
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, previewUseCase, analysis)
                stateText.text = "تمام بدن در تصویر باشد؛ یک شنا کامل انجام بده"
            } catch (e: Exception) {
                stateText.text = "دوربین در دسترس نیست: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processPose(result: PoseLandmarkerResult) {
        if (paused) return
        if (result.landmarks().isEmpty()) {
            stateText.text = "بدن پیدا نشد؛ کمی عقب‌تر برو و نور را بیشتر کن"
            return
        }
        val p = result.landmarks()[0]
        if (p.size < 29) {
            stateText.text = "بدن کامل در تصویر دیده نمی‌شود"
            return
        }

        // Use whichever arm is more clearly visible. Front-facing camera angles can hide one elbow.
        val leftConfidence = minOf(
            p[11].visibility().orElse(0f), p[13].visibility().orElse(0f), p[15].visibility().orElse(0f)
        )
        val rightConfidence = minOf(
            p[12].visibility().orElse(0f), p[14].visibility().orElse(0f), p[16].visibility().orElse(0f)
        )
        val leftAngle = if (leftConfidence >= 0.22f)
            angle(p[11].x(), p[11].y(), p[13].x(), p[13].y(), p[15].x(), p[15].y()) else -1.0
        val rightAngle = if (rightConfidence >= 0.22f)
            angle(p[12].x(), p[12].y(), p[14].x(), p[14].y(), p[16].x(), p[16].y()) else -1.0

        val elbowAngle = when {
            leftAngle >= 0 && rightAngle >= 0 -> if (leftConfidence >= rightConfidence) leftAngle else rightAngle
            leftAngle >= 0 -> leftAngle
            rightAngle >= 0 -> rightAngle
            else -> {
                stateText.text = "آرنج‌ها دیده نمی‌شوند؛ گوشی را روبه‌روی خودت بگذار"
                return
            }
        }

        // Deliberately avoid the old strict shoulder-hip-ankle angle gate:
        // it rejected valid push-ups when the phone was low and facing the athlete.
        if (elbowAngle < 122.0) {
            isDown = true
            stateText.text = "پایین؛ حالا کامل بالا بیا"
        } else if (elbowAngle > 148.0 && isDown) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAccepted > 700) {
                reps++
                lastAccepted = now
                countText.text = toPersian(reps)
                stateText.text = "✓ تکرار ثبت شد"
                preview.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            }
            isDown = false
        } else {
            stateText.text = if (isDown) "کمی بیشتر بالا بیا" else "آماده؛ پایین برو"
        }
    }

    private fun angle(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Double {
        val ux = (ax - bx).toDouble()
        val uy = (ay - by).toDouble()
        val vx = (cx - bx).toDouble()
        val vy = (cy - by).toDouble()
        val dot = ux * vx + uy * vy
        val denom = sqrt(ux * ux + uy * uy) * sqrt(vx * vx + vy * vy)
        if (denom == 0.0) return 0.0
        return Math.toDegrees(acos((dot / denom).coerceIn(-1.0, 1.0)))
    }

    private fun toPersian(n: Int) = n.toString().map {
        if (it in '0'..'9') ('۰'.code + it.code - '0'.code).toChar() else it
    }.joinToString("")

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCamera()
        else stateText.text = "برای شمارش شنا اجازه دوربین لازم است"
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        if (::landmarker.isInitialized) landmarker.close()
    }
}
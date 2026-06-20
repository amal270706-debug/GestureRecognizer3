package com.example.gesturerecognizer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var tvGesture: TextView
    private lateinit var tvConfidence: TextView

    private lateinit var cameraExecutor: ExecutorService
    private var gestureRecognizer: GestureRecognizer? = null

    companion object {
        private const val TAG = "GestureRecognizer"
        private const val REQUEST_CAMERA = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        tvGesture = findViewById(R.id.tvGesture)
        tvConfidence = findViewById(R.id.tvConfidence)

        cameraExecutor = Executors.newSingleThreadExecutor()

        // Запрашиваем разрешение камеры
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) {
            initGestureRecognizer()
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                REQUEST_CAMERA
            )
        }
    }

    // Инициализация модели MediaPipe
    private fun initGestureRecognizer() {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("gesture_recognizer.task")
                .build()

            val options = GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, _ -> handleResult(result) }
                .setErrorListener { error -> Log.e(TAG, "Ошибка: ${error.message}") }
                .build()

            gestureRecognizer = GestureRecognizer.createFromOptions(this, options)
            Log.d(TAG, "Модель загружена успешно")

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка загрузки модели: ${e.message}")
            tvGesture.text = "Ошибка загрузки модели"
        }
    }

    // Запуск камеры
    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            // Превью
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            // Анализ кадров
            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        processImage(imageProxy)
                    }
                }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA, // фронтальная камера
                    preview,
                    imageAnalyzer
                )
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка камеры: ${e.message}")
            }

        }, ContextCompat.getMainExecutor(this))
    }

    // Обработка каждого кадра
    private fun processImage(imageProxy: ImageProxy) {
        val bitmap = imageProxy.toBitmap()

        // Исправляем поворот для фронтальной камеры
        val matrix = android.graphics.Matrix()
        matrix.postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
        matrix.postScale(-1f, 1f, bitmap.width / 2f, bitmap.height / 2f) // зеркалим по горизонтали

        val correctedBitmap = android.graphics.Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
        )

        val mpImage = BitmapImageBuilder(correctedBitmap).build()
        val frameTime = imageProxy.imageInfo.timestamp / 1_000_000

        gestureRecognizer?.recognizeAsync(mpImage, frameTime)
        imageProxy.close()
    }

    // Обработка результата распознавания
    private fun handleResult(result: GestureRecognizerResult) {
        runOnUiThread {
            if (result.gestures().isNotEmpty() && result.gestures()[0].isNotEmpty()) {
                val gesture = result.gestures()[0][0]
                val name = translateGesture(gesture.categoryName())
                val confidence = (gesture.score() * 100).toInt()

                tvGesture.text = name
                tvConfidence.text = "Уверенность: $confidence%"
            } else {
                tvGesture.text = "Жест не распознан"
                tvConfidence.text = ""
            }
        }
    }

    // Перевод названий жестов на русский
    private fun translateGesture(name: String): String {
        return when (name) {
            "Thumb_Up"     -> "👍 Большой палец вверх"
            "Thumb_Down"   -> "👎 Большой палец вниз"
            "Open_Palm"    -> "✋ Открытая ладонь"
            "Closed_Fist"  -> "✊ Кулак"
            "Victory"      -> "✌️ Победа"
            "ILoveYou"     -> "🤟 Рок"
            "Pointing_Up"  -> "☝️ Указатель вверх"
            "None"         -> "Жест не распознан"
            else           -> name
        }
    }

    // Ответ на запрос разрешения
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            initGestureRecognizer()
            startCamera()
        } else {
            tvGesture.text = "Нет доступа к камере"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        gestureRecognizer?.close()
    }
}
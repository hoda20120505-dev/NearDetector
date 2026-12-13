// 依存関係 (app/build.gradle.kts)
//   implementation("androidx.camera:camera-camera2:1.3.4")
//   implementation("androidx.camera:camera-lifecycle:1.3.4")
//   implementation("androidx.camera:camera-view:1.3.4")
//   implementation("com.google.mlkit:face-detection:16.1.6")
//
// AndroidManifest.xml
//   <uses-permission android:name="android.permission.CAMERA" />

package com.example.neardetector

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions

/**
 * 顔の幅が画像幅に占める割合(ratio)を返す。大きいほど近い。
 * 最初は ratio を画面に表示して、30cm などで実測してしきい値を決める。
 */
class FaceDistanceAnalyzer(
    private val thresholdRatio: Float = 0.45f,   // これ以上なら「近い」
    private val intervalMs: Long = 1000L,        // 検出間隔（電池節約）
    private val onResult: (ratio: Float?, tooClose: Boolean) -> Unit
) : ImageAnalysis.Analyzer {

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .build()
    )
    private var lastRun = 0L

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        val mediaImage = imageProxy.image
        if (mediaImage == null || now - lastRun < intervalMs) {
            imageProxy.close()
            return
        }
        lastRun = now

        val rotation = imageProxy.imageInfo.rotationDegrees
        // 回転後の画像の幅
        val uprightWidth =
            if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width

        val input = InputImage.fromMediaImage(mediaImage, rotation)
        detector.process(input)
            .addOnSuccessListener { faces ->
                val face = faces.maxByOrNull { it.boundingBox.width() }
                if (face == null) {
                    onResult(null, false)
                } else {
                    val ratio = face.boundingBox.width().toFloat() / uprightWidth
                    onResult(ratio, ratio >= thresholdRatio)
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }
}

// 使い方 (Activity 内)
//   val analysis = ImageAnalysis.Builder()
//       .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
//       .build()
//   analysis.setAnalyzer(ContextCompat.getMainExecutor(this),
//       FaceDistanceAnalyzer { ratio, tooClose -> /* 表示や警告 */ })
//   cameraProvider.bindToLifecycle(
//       this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)

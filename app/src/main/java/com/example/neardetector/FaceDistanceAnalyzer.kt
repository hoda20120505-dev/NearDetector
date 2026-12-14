package com.example.neardetector

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions

/**
 * インカメラの映像から顔の幅を検出し、顔までの距離(cm)を推定する。
 * 距離 = 顔の実際の幅 × 焦点距離(px) ÷ 画像上の顔の幅(px)
 * 顔が見つからなければ null を返す。
 */
class FaceDistanceAnalyzer(
    private val focalLengthMm: Float?,
    private val sensorWidthMm: Float?,
    private val intervalMs: Long = 1000L,
    private val onResult: (distanceCm: Float?) -> Unit
) : ImageAnalysis.Analyzer {

    companion object {
        private const val FACE_WIDTH_CM = 14f
        // カメラ情報が取れなかったときの仮の値（長辺の画角を約75度と仮定）
        private const val FALLBACK_DIVISOR = 1.535f
    }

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

        val longSidePx = maxOf(imageProxy.width, imageProxy.height).toFloat()
        val focalPx =
            if (focalLengthMm != null && sensorWidthMm != null && sensorWidthMm > 0f) {
                focalLengthMm * longSidePx / sensorWidthMm
            } else {
                longSidePx / FALLBACK_DIVISOR
            }

        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        detector.process(input)
            .addOnSuccessListener { faces ->
                val face = faces.maxByOrNull { it.boundingBox.width() }
                if (face == null || face.boundingBox.width() <= 0) {
                    onResult(null)
                } else {
                    onResult(FACE_WIDTH_CM * focalPx / face.boundingBox.width())
                }
            }
            .addOnFailureListener { onResult(null) }
            .addOnCompleteListener { imageProxy.close() }
    }
}

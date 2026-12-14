package com.example.neardetector

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService

/**
 * バックグラウンドでインカメラを動かし、顔が ALERT_CM 未満に近づいたら通知で知らせる。
 * 画面が消えている間はカメラを止めて電池を節約する。
 */
class DistanceService : LifecycleService() {

    companion object {
        const val ACTION_STOP = "com.example.neardetector.STOP"

        /** この距離(cm)より近づいたら通知 */
        const val ALERT_CM = 20f

        /** 推定距離のずれを直す係数。実際より遠く出るなら小さく、近く出るなら大きくする */
        const val CALIBRATION = 1.15f

        private const val CH_MONITOR = "monitor"
        private const val CH_ALERT = "alert"
        private const val ID_MONITOR = 1
        private const val ID_ALERT = 2
        private const val COOLDOWN_MS = 30_000L   // 通知を連続で鳴らさない間隔
        private const val NEED_COUNT = 2          // 連続で何回近いと判定したら通知するか

        @Volatile
        var isRunning = false
    }

    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var focalMm: Float? = null
    private var sensorWidthMm: Float? = null
    private var closeCount = 0
    private var lastAlert = -COOLDOWN_MS

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> unbindCamera()
                Intent.ACTION_SCREEN_ON -> bindCamera()
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            analysis?.targetRotation = currentRotation()
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createChannels()
        ServiceCompat.startForeground(
            this, ID_MONITOR, buildMonitor("準備中…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        )
        loadCameraInfo()

        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        (getSystemService(DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, null)

        val pm = getSystemService(PowerManager::class.java)
        if (pm.isInteractive) bindCamera()
        else updateMonitor("画面オフ中は停止しています")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) stopSelf()
        // 強制終了後に勝手に再起動しない（バックグラウンドからカメラを開けないため）
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        unregisterReceiver(screenReceiver)
        (getSystemService(DISPLAY_SERVICE) as DisplayManager)
            .unregisterDisplayListener(displayListener)
        unbindCamera()
        super.onDestroy()
    }

    // ---- カメラ ----

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                val a = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(currentRotation())
                    .build()
                a.setAnalyzer(
                    ContextCompat.getMainExecutor(this),
                    FaceDistanceAnalyzer(focalMm, sensorWidthMm) { cm -> handleDistance(cm) }
                )
                analysis = a
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, a)
                updateMonitor("顔を探しています…")
            } catch (e: Exception) {
                updateMonitor("カメラを開けません")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun unbindCamera() {
        provider?.unbindAll()
        analysis = null
        closeCount = 0
        updateMonitor("画面オフ中は停止しています")
    }

    private fun currentRotation(): Int {
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        return dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    /** インカメラの焦点距離とセンサーの幅を取得（距離の計算に使う） */
    private fun loadCameraInfo() {
        try {
            val cm = getSystemService(CAMERA_SERVICE) as CameraManager
            for (id in cm.cameraIdList) {
                val c = cm.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT) {
                    focalMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                    sensorWidthMm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width
                    break
                }
            }
        } catch (e: Exception) {
            // 取れなければ仮の画角で計算する
        }
    }

    // ---- 判定と通知 ----

    private fun handleDistance(rawCm: Float?) {
        if (rawCm == null) {
            closeCount = 0
            updateMonitor("顔が見つかりません")
            return
        }
        val cm = rawCm * CALIBRATION
        updateMonitor("現在 %.0f cm（%.0f cm未満で通知）".format(cm, ALERT_CM))

        if (cm < ALERT_CM) {
            closeCount++
            val now = SystemClock.elapsedRealtime()
            if (closeCount >= NEED_COUNT && now - lastAlert > COOLDOWN_MS) {
                lastAlert = now
                sendAlert(cm)
            }
        } else {
            closeCount = 0
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "動作状況", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "近すぎ警告", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300)
            }
        )
    }

    private fun buildMonitor(text: String): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, DistanceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_MONITOR)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("近すぎ警告 動作中")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "停止", stop)
            .build()
    }

    private fun updateMonitor(text: String) {
        getSystemService(NotificationManager::class.java).notify(ID_MONITOR, buildMonitor(text))
    }

    private fun sendAlert(cm: Float) {
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("画面が近すぎます")
            .setContentText("約%.0f cm です。少し離してください".format(cm))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
    }
}

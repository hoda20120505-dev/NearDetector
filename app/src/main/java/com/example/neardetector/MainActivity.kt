package com.example.neardetector

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var status: TextView
    private lateinit var button: Button

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasCameraPermission()) startMonitoring()
            else status.text = "カメラ権限が必要です"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
        }
        button = Button(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(status)
            addView(button)
        }
        setContentView(root)

        button.setOnClickListener {
            if (DistanceService.isRunning) stopMonitoring() else requestAndStart()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh(DistanceService.isRunning)
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestAndStart() {
        val permissions = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun startMonitoring() {
        ContextCompat.startForegroundService(this, Intent(this, DistanceService::class.java))
        refresh(true)
    }

    private fun stopMonitoring() {
        stopService(Intent(this, DistanceService::class.java))
        refresh(false)
    }

    private fun refresh(running: Boolean) {
        status.text = if (running) {
            "動作中\n画面に %.0f cm 未満まで近づくと通知します".format(DistanceService.ALERT_CM)
        } else {
            "停止中"
        }
        button.text = if (running) "停止する" else "開始する"
    }
}

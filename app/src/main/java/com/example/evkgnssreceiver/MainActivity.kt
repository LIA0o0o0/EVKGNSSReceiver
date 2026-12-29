package com.example.evkgnssreceiver

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.location.LocationManagerCompat
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {
    private lateinit var session: MeasurementSession
    private var requesting = false
    private var enableWhenGranted = false
    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        requesting = false
        session.permissionsChanged()
        if (enableWhenGranted) {
            enableWhenGranted = false
            if (hasLocation()) startMeasurementService()
            else message("背景量測需要精確位置權限")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        session = MeasurementSession.obtain(applicationContext)
        session.attach(this)
    }

    override fun onStart() {
        super.onStart()
        session.visible(true)
    }

    override fun onResume() {
        super.onResume()
        session.resumed(true)
    }

    override fun onPause() {
        session.resumed(false)
        super.onPause()
    }

    override fun onStop() {
        session.visible(false)
        super.onStop()
    }

    override fun onDestroy() {
        session.detach(this)
        super.onDestroy()
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    internal fun requestLocation() {
        if (requesting) return
        requesting = true
        permissions.launch(arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        ))
    }

    internal fun enableBackground() {
        if (session.starting || session.backgroundActive || requesting) return
        val manager = getSystemService(LocationManager::class.java)
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) {
            Snackbar.make(findViewById(R.id.root), "請先開啟手機定位，再啟用背景量測", Snackbar.LENGTH_LONG)
                .setAction("定位設定") { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                .show()
            return
        }
        if (!hasLocation()) {
            enableWhenGranted = true
            requestLocation()
        } else startMeasurementService()
    }

    private fun startMeasurementService() {
        session.requestService()
        try {
            startForegroundService(Intent(this, MeasurementService::class.java))
        } catch (error: RuntimeException) {
            Log.w("EVK", "Cannot start measurement service", error)
            session.serviceFailed()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requesting = true
            permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    internal fun disableBackground() {
        stopService(Intent(this, MeasurementService::class.java))
    }

    private fun message(text: String) {
        Snackbar.make(findViewById(R.id.root), text, Snackbar.LENGTH_LONG).show()
    }
}

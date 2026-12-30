package com.kurob.blooddisplay

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Aktivitas tunggal Compose Material 3: layar laptop (SurfaceView di belakang) saat
 * tersambung, halaman utama saat tidak. Izin NEARBY_WIFI_DEVICES (Android 13+) hanya
 * diperlukan untuk mDNS di beberapa perangkat; diminta saat pengguna menyalakan Wi-Fi.
 */
class MainActivity : ComponentActivity() {
    private lateinit var log: AppLog
    private lateinit var screen: ScreenView
    private lateinit var model: StreamModel

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pairingTicker = object : Runnable {
        override fun run() {
            model.checkPairing()
            mainHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        log = AppLog(applicationContext)
        screen = ScreenView(this)
        model = StreamModel(applicationContext, log, screen)

        // Log pertama: versi app, dan apakah sebelumnya berhenti mendadak.
        val prefs = getSharedPreferences("blood-display", MODE_PRIVATE)
        val version = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        } catch (_: Exception) {
            "?"
        }
        log.add(getString(R.string.log_opened, version))
        if (prefs.getBoolean("sedang-terbuka", false)) {
            log.add(getString(R.string.log_stopped_without_notice))
        }
        prefs.edit().putBoolean("sedang-terbuka", true).apply()

        screen.onResize = { model.attach(window) }

        model.onStateChange = { state ->
            mainHandler.post { applyImmersive(state is StreamModel.State.Playing) }
        }
        model.onPairingCodeChange = { code ->
            mainHandler.post {
                if (code != null) {
                    mainHandler.removeCallbacks(pairingTicker)
                    mainHandler.post(pairingTicker)
                } else {
                    mainHandler.removeCallbacks(pairingTicker)
                }
            }
        }

        setContent {
            BloodDisplayTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Layar tetap ada di belakang halaman utama: dari sinilah ukuran dibaca.
                        AndroidView(factory = { screen }, modifier = Modifier.fillMaxSize())
                        if (!model.isPlaying) {
                            HomeScreen(model)
                        } else if (model.showsNumbers) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .displayCutoutPadding(),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                NumbersOverlay(model.lastReport, model)
                            }
                        }
                        if (model.isInterrupted) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant,
                                    tonalElevation = 6.dp,
                                ) {
                                    androidx.compose.material3.Text(
                                        text = getString(R.string.reconnecting),
                                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.appBecameActive()
    }

    override fun onStop() {
        super.onStop()
        getSharedPreferences("blood-display", MODE_PRIVATE)
            .edit().putBoolean("sedang-terbuka", false).apply()
        log.add(getString(R.string.log_background))
        model.appWentToBackground()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pairingTicker)
        super.onDestroy()
    }

    /**
     * Banyak perangkat menurunkan refresh layarnya selama tidak disentuh, padahal di sini yang bergerak mouse
     * laptop. Selama layar laptop tampil, yang diminta refresh tertinggi pada ukuran layar yang sekarang.
     */
    private fun askForFastDisplay(playing: Boolean) {
        val display = window.decorView.display ?: return
        val now = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate }
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (playing) best?.modeId ?: 0 else 0 }
    }

    private fun applyImmersive(playing: Boolean) {
        askForFastDisplay(playing)
        if (playing) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    /** Diminta dari HomeScreen saat sakelar Wi-Fi dinyalakan. */
    fun requestWifiPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES), 7)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Tanpa izin ini mDNS mungkin tidak terlihat laptop; app tetap berjalan lewat kabel
        // dan alamat langsung. Tidak ada yang perlu dilakukan di sini.
    }
}

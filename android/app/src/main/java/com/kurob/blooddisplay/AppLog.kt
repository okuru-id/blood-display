package com.kurob.blooddisplay

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Catatan yang terlihat di dalam app, ikut muncul di logcat, dan disimpan di berkas supaya
 * masih bisa dibaca sesudah app ditutup atau crash. Pasangan `AppLog` di app iOS.
 */
class AppLog(context: Context) {
    /** Dipanggil di utas utama setiap catatan bertambah. */
    @Volatile
    var onChange: ((List<String>) -> Unit)? = null

    var lines: List<String> by mutableStateOf(emptyList())
        private set

    private val clock = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US)
    private val file = File(context.filesDir, "catatan.txt")
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "blood-display.catatan").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    init {
        try {
            if (file.exists()) {
                val saved = file.readText()
                lines = saved.lines().filter { it.isNotEmpty() }.takeLast(LIMIT)
            }
        } catch (_: Exception) {
        }
    }

    fun add(text: String) {
        val line = synchronized(clock) { "${clock.format(Date())}  $text" }
        val snapshot: List<String>
        synchronized(lock) {
            val current = lines
            val next = if (current.size >= LIMIT) {
                current.drop(current.size - LIMIT + 1) + line
            } else {
                current + line
            }
            lines = next
            snapshot = next
        }
        Log.i(TAG, text)
        main.post { onChange?.invoke(snapshot) }
        writer.execute {
            try {
                file.appendText(line + "\n")
            } catch (_: Exception) {
            }
        }
    }

    val text: String get() = lines.joinToString("\n")

    companion object {
        private const val LIMIT = 500
        private const val TAG = "BloodDisplay"
    }
}

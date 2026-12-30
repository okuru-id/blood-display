package com.kurob.blooddisplay

import android.content.Context
import android.net.wifi.WifiManager

/**
 * Menahan radio Wi-Fi tetap bangun selama layar laptop tampil lewat Wi-Fi. Tanpa ini radio boleh tidur
 * di antara paket, dan letak penunjuk mouse datang bergerombol. Berlaku selama app tampil dan layar
 * menyala, jadi tidak menguras baterai di belakang layar. Hanya disentuh di antrean `LaptopServer`.
 */
class RadioAwake(context: Context) {
    private val lock: WifiManager.WifiLock? = try {
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "blood-display:layar")
            .apply { setReferenceCounted(false) }
    } catch (_: Exception) {
        null
    }

    fun hold(on: Boolean) {
        try {
            if (on) lock?.acquire() else if (lock?.isHeld == true) lock.release()
        } catch (_: Exception) {
            // Tanpa kunci ini semuanya tetap jalan, hanya kurang halus.
        }
    }
}

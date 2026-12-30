package com.kurob.blooddisplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Mengiklankan Android ini di jaringan sebagai `_blooddisplay._tcp`, pasangan bagian 1 dari
 * `protokol-wifi.md`: port dari SRV (9001 bila kosong), TXT `v=1` dan `id=<32 hex>`.
 *
 * Di Android NSD tidak bisa memilih port — bila 9001 sibuk, port acak yang dipakai, dan laptop
 * membacanya dari SRV seperti biasa.
 */
class MdnsAdvertiser(private val context: Context) {
    var onReady: ((Int) -> Unit)? = null
    var onTrouble: ((String) -> Unit)? = null

    private val executor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "blood-display.mdns").apply { isDaemon = true }
        }
    private val nsd: NsdManager =
        context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var registration: NsdManager.RegistrationListener? = null
    private var serviceInfo: NsdServiceInfo? = null
    private var stopped = false

    fun start(serviceName: String, id: String, preferredPort: Int = WifiListener.USUAL_PORT) {
        stopped = false
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = preferredPort
            setAttribute("v", "1")
            setAttribute("id", id)
        }
        serviceInfo = info
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) {
                if (stopped) return
                val port = serviceInfo?.port ?: preferredPort
                Log.i(TAG, "terdaftar ${serviceInfo?.serviceName} port $port")
                onReady?.invoke(port)
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                if (stopped) return
                Log.w(TAG, "registrasi mDNS gagal kode $errorCode")
                // Nama bentrok atau port sibuk: coba lagi sebentar lagi dengan nama yang sama.
                executor.schedule({
                    if (!stopped) start(serviceName, id, preferredPort)
                }, 3, TimeUnit.SECONDS)
                onTrouble?.invoke("Wi-Fi is not ready yet: registration failed ($errorCode)")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
        }
        registration = listener
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "registerService gagal: ${e.message}")
            onTrouble?.invoke(e.message ?: "mDNS tidak bisa dibuka")
        }
    }

    fun stop() {
        stopped = true
        executor.shutdownNow()
        registration?.let {
            try {
                nsd.unregisterService(it)
            } catch (_: Exception) {
            }
        }
        registration = null
        serviceInfo = null
    }

    companion object {
        const val SERVICE_TYPE = "_blooddisplay._tcp"
        private const val TAG = "BloodDisplay"
    }
}

/** Pendengar multi-cast yang membuat jawaban mDNS masuk; di Android wajib dipegang selama NSD hidup. */
class MulticastLockHolder(context: Context) {
    private val wifi = context.applicationContext
        .getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
    private var lock: android.net.wifi.WifiManager.MulticastLock? = null

    fun acquire() {
        if (lock != null) return
        try {
            lock = wifi.createMulticastLock("blood-display").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            lock = null
        }
    }

    fun release() {
        lock?.let {
            try {
                if (it.isHeld) it.release()
            } catch (_: Exception) {
            }
        }
        lock = null
    }
}

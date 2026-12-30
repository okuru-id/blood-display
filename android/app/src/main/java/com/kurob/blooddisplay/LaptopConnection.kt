package com.kurob.blooddisplay

import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Satu sambungan dari laptop. Membaca di utasnya sendiri dan menulis lewat antrean, jadi tidak ada
 * yang menunggu di belakang layar atau dekoder. Pasangan `LaptopConnection` di iOS.
 */
class LaptopConnection(
    private val transport: Transport,
    /** Sidik sertifikat laptop. Lewat kabel tidak ada. */
    val fingerprint: ByteArray? = null,
    initiallyTrusted: Boolean = true,
) {
    var onMessage: ((LaptopConnection, LaptopMessage) -> Unit)? = null
    var onClose: ((LaptopConnection, String) -> Unit)? = null

    val stats = StreamStats()

    /** Hanya ada di sambungan Wi-Fi. */
    val cursorKey: CursorKey? = if (fingerprint == null) null else CursorKey()

    val isWireless: Boolean get() = fingerprint != null

    /** Hanya disentuh di utas pembaca. */
    var features = LaptopFeatures()

    /** Hanya disentuh di utas pembaca, dan sesudah pembacanya selesai. */
    var pairing: PairingState? = null

    data class PairingState(val attempt: PairingAttempt, val name: String)

    private val writer: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "blood-display.tulis").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
        }

    /** Hanya disentuh di antrean `writer`. */
    @Volatile
    private var open = true
    private var pingTask: java.util.concurrent.ScheduledFuture<*>? = null

    private val lock = ReentrantLock()
    private var trusted: Boolean = initiallyTrusted

    /** Boleh menerima salam, menampilkan layar, dan menerima masukan. */
    val isTrusted: Boolean get() = lock.withLock { trusted }

    init {
        transport.patienceSeconds = if (initiallyTrusted) SILENCE_SECONDS else STRANGER_SILENCE_SECONDS
    }

    fun start(firstMessage: JSONObject) {
        send(firstMessage)
        if (isTrusted) {
            startPinging()
        } else {
            giveUpOnStranger()
        }
        val thread = Thread({ readLoop() }, "blood-display.baca").apply {
            priority = Thread.MAX_PRIORITY
        }
        thread.start()
    }

    /** Dipanggil di utas pembaca sesudah pemasangan berhasil. */
    fun trust(hello: JSONObject) {
        val newly = lock.withLock {
            val was = trusted
            trusted = true
            !was
        }
        send(hello)
        if (!newly) return
        transport.patienceSeconds = SILENCE_SECONDS
        startPinging()
    }

    fun send(message: JSONObject) {
        val data = Wire.frame(message)
        queue { write(data) }
    }

    /** Sesudah sambungannya selesai, tidak ada lagi yang ditulis. */
    private fun queue(work: () -> Unit) {
        try {
            writer.execute(work)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    /** Mengirim pesan terakhir, lalu menutup. Kembali sesudah pesannya diserahkan ke sistem. */
    fun close(message: JSONObject? = null) {
        try {
            writer.submit {
                if (message != null) write(Wire.frame(message))
                if (open) transport.finish()
            }.get(2, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
    }

    /** Untuk sambungan yang tidak jadi dipakai, sebelum `start`. */
    fun discard() {
        transport.release()
        writer.shutdown()
    }

    private fun startPinging() {
        queue {
            if (!open || pingTask != null) return@queue
            pingTask = writer.scheduleAtFixedRate({
                write(
                    Wire.frame(JSONObject().apply {
                        put("type", "ping")
                        put("t", kotlin.math.round(StreamStats.now() * 1000) / 1000.0)
                    }),
                )
            }, 0, 1, TimeUnit.SECONDS)
        }
    }

    private fun giveUpOnStranger() {
        writer.schedule({
            if (open && !isTrusted) transport.finish()
        }, STRANGER_SILENCE_SECONDS.toLong(), TimeUnit.SECONDS)
    }

    private fun write(data: ByteArray) {
        if (open) transport.write(data)
    }

    private fun readLoop() {
        var why = ""
        try {
            while (true) {
                val head = transport.read(4) ?: break
                var length = 0
                for (byte in head) length = (length shl 8) or (byte.toInt() and 0xFF)
                val limit = if (isTrusted) Wire.LARGEST_FRAME else STRANGER_FRAME
                if (length <= 0 || length > limit) {
                    why = "data from the laptop cannot be read"
                    break
                }
                val payload = transport.read(length) ?: break
                onMessage?.invoke(this, Wire.parse(payload))
            }
        } catch (_: Exception) {
        }
        if (why.isEmpty()) why = transport.ending
        try {
            writer.submit {
                open = false
                pingTask?.cancel(false)
                pingTask = null
                transport.release()
            }.get(2, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
        writer.shutdown()
        onClose?.invoke(this, why)
    }

    companion object {
        private const val SILENCE_SECONDS = 8
        private const val STRANGER_SILENCE_SECONDS = 20

        /** Yang belum terpasang hanya boleh mengirim pesan pendek. */
        private const val STRANGER_FRAME = 4096
    }
}

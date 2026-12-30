package com.kurob.blooddisplay

import java.net.DatagramSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Kunci kursor satu sambungan. Tiap datagram: penghitung 8 byte, lalu isi bersandi
 * AES-256-GCM. Pasangan `CursorKey` di iOS, yang memakai ChaCha20-Poly1305: Android tidak punya
 * ChaCha20-Poly1305 untuk `Cipher` di semua API, jadi di sini AES-GCM yang format luarnya sama
 * persis (penghitung 8 byte BE | nonce 12 byte = 4 nol + penghitung | ciphertext | tag 16 byte),
 * dan laptop membaca keduanya (lihat `net.blood`).
 *
 * Kunci ini baru untuk tiap sambungan, dan hanya datang lewat TLS di `hello`.
 */
class CursorKey(val secret: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }) {
    private val lastCount = AtomicLong(0)

    /** Datagram sah pertama sudah diakui ke laptop. */
    @Volatile
    var confirmed: Boolean = false
        private set

    val base64: String
        get() = java.util.Base64.getEncoder().encodeToString(secret)

    /**
     * `null` untuk yang tidak bisa dibuka, dan untuk yang tidak lebih baru dari yang terakhir.
     * Mengembalikan teks JSON dan apakah ini datagram sah yang pertama.
     */
    fun open(datagram: ByteArray): Pair<ByteArray, Boolean>? {
        if (datagram.size <= 24) return null
        val count = ByteBuffer.wrap(datagram, 0, 8).order(ByteOrder.BIG_ENDIAN).long
        if (count <= lastCount.get()) return null
        val nonce = ByteArray(12)
        System.arraycopy(datagram, 0, nonce, 4, 8)
        val ciphertext = datagram.copyOfRange(8, datagram.size)
        val text = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, nonce))
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            return null
        }
        lastCount.set(count)
        val first = !confirmed
        confirmed = true
        return text to first
    }
}

/**
 * Satu port UDP untuk letak penunjuk mouse. Letak yang hilang tidak dikirim ulang; yang berikutnya
 * lebih berguna. Pasangan `CursorReceiver` di iOS (di sana soket IPv6 dual-stack).
 */
class CursorReceiver(private val received: (ByteArray) -> Unit) : AutoCloseable {
    val socket: DatagramSocket = DatagramSocket(0).apply {
        broadcast = true
    }

    val port: Int get() = socket.localPort

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "blood-display.kursor").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
    }
    @Volatile
    private var running = true

    init {
        executor.execute {
            val buffer = ByteArray(2048)
            val packet = java.net.DatagramPacket(buffer, buffer.size)
            while (running) {
                try {
                    packet.length = buffer.size
                    socket.receive(packet)
                    received(packet.data.copyOf(packet.length))
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
    }

    fun stop() {
        running = false
        try {
            socket.close()
        } catch (_: Exception) {
        }
        executor.shutdownNow()
    }

    override fun close() = stop()
}

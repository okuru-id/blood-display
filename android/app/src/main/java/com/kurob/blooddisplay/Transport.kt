package com.kurob.blooddisplay

import android.content.res.Resources
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket

/**
 * Jalan data ke satu laptop. Pembacaan menunggu di utas pemanggilnya.
 * Pasangan `Transport` di iOS — di sana kabel adalah soket mentah ke usbmuxd; di Android kabel
 * adalah forward adb dari laptop ke port yang sama di perangkat ini.
 */
interface Transport : AutoCloseable {
    /** Kenapa pembacaan terakhir berhenti. */
    val ending: String

    /** Lama diam yang masih ditunggu, dalam detik. */
    var patienceSeconds: Int

    /** `null` kalau jalannya putus atau terlalu lama diam. */
    fun read(count: Int): ByteArray?

    fun write(data: ByteArray)

    /** Mengirim sisa data lalu menghentikan pembacanya. */
    fun finish()

    /** Dipanggil sekali, sesudah pembacanya berhenti. */
    fun release()
}

/** Kabel: soket TCP biasa. Di perangkat sungguhan ini ujung dari `adb forward tcp:9000 tcp:9000`. */
class CableTransport(private val socket: Socket) : Transport {
    @Volatile
    private var endReason = ""

    override val ending: String get() = endReason

    override var patienceSeconds: Int = 0
        set(value) {
            field = value
            try {
                socket.soTimeout = if (value > 0) value * 1000 else 0
            } catch (_: Exception) {
            }
        }

    private val input: InputStream = socket.getInputStream()
    private val output: OutputStream = socket.getOutputStream()

    override fun read(count: Int): ByteArray? {
        val data = ByteArray(count)
        var got = 0
        try {
            while (got < count) {
                val n = input.read(data, got, count - got)
                if (n < 0) {
                    endReason = "the laptop closed the connection, or the cable came off"
                    return null
                }
                if (n == 0) continue
                got += n
            }
        } catch (e: java.net.SocketTimeoutException) {
            endReason = "the laptop was silent for $patienceSeconds seconds"
            return null
        } catch (e: Exception) {
            endReason = "the connection broke: ${e.message}"
            return null
        }
        return data
    }

    override fun write(data: ByteArray) {
        try {
            synchronized(output) {
                output.write(data)
                output.flush()
            }
        } catch (_: Exception) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    override fun finish() {
        try {
            socket.shutdownInput()
        } catch (_: Exception) {
        }
        try {
            socket.shutdownOutput()
        } catch (_: Exception) {
        }
    }

    override fun release() {
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    override fun close() = release()
}

/** Wi-Fi: TLS 1.3, jabat tangannya sudah selesai sebelum sini. */
class WifiTransport(private val socket: SSLSocket) : Transport {
    @Volatile
    private var endReason = ""

    override val ending: String get() = endReason

    override var patienceSeconds: Int = 8
        set(value) {
            field = value
            try {
                socket.soTimeout = if (value > 0) value * 1000 else 0
            } catch (_: Exception) {
            }
        }

    private val input: InputStream = socket.inputStream
    private val output: OutputStream = socket.outputStream

    /** Sidik sertifikat lawan. TLS sudah memastikan lawannya memegang kuncinya. */
    val peerFingerprint: ByteArray?
        get() = try {
            val chain = socket.session.peerCertificates
            val first = chain.firstOrNull() as? X509Certificate ?: return null
            SecureIdentity.fingerprintOf(first)
        } catch (_: Exception) {
            null
        }

    override fun read(count: Int): ByteArray? {
        val data = ByteArray(count)
        var got = 0
        try {
            while (got < count) {
                val n = input.read(data, got, count - got)
                if (n < 0) {
                    endReason = "the laptop closed the connection"
                    return null
                }
                got += n
            }
        } catch (e: java.net.SocketTimeoutException) {
            endReason = "the laptop was silent for $patienceSeconds seconds"
            return null
        } catch (e: Exception) {
            endReason = "Wi-Fi putus: ${e.message}"
            return null
        }
        return data
    }

    override fun write(data: ByteArray) {
        try {
            synchronized(output) {
                output.write(data)
                output.flush()
            }
        } catch (_: Exception) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    override fun finish() {
        try {
            output.flush()
        } catch (_: Exception) {
        }
        try {
            socket.shutdownInput()
        } catch (_: Exception) {
        }
        try {
            socket.shutdownOutput()
        } catch (_: Exception) {
        }
    }

    override fun release() {
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    override fun close() = release()

    companion object {
        @Suppress("unused")
        private val UNUSED = Resources.getSystem()
    }
}

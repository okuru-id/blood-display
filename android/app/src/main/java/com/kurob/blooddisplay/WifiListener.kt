package com.kurob.blooddisplay

import android.content.Context
import android.util.Log
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket

/**
 * Mengiklankan Android ini di jaringan dan menerima sambungan TLS dari laptop. Siapa lawannya dan
 * boleh apa, diputuskan `LaptopServer`. Pasangan `WifiListener` di iOS.
 *
 * Urutannya seperti iOS: dengarkan TLS dulu (9001 bila kosong, port lain bila tidak), lalu
 * iklankan port yang sungguhan dipakai itu lewat mDNS `_blooddisplay._tcp`.
 */
class WifiListener(
    context: Context,
    private val identity: SecureIdentity,
    private val id: String,
) {
    sealed interface Event {
        data class Ready(val port: Int) : Event
        data class Trouble(val why: String) : Event
    }

    /** Dipanggil di utas pendengar. */
    var onEvent: ((Event) -> Unit)? = null

    /** Dipanggil di utas penerima, dengan transport dan sidik sertifikat laptop. */
    var onConnection: ((WifiTransport, ByteArray) -> Unit)? = null

    private val appContext = context.applicationContext
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "blood-display.wifi").apply { isDaemon = true }
    }
    private val multicast = MulticastLockHolder(appContext)
    private var serverSocket: SSLServerSocket? = null
    private var mdns: MdnsAdvertiser? = null
    @Volatile
    private var running = false
    private var port = USUAL_PORT

    fun start() {
        if (running) return
        running = true
        multicast.acquire()
        Thread({ listenLoop() }, "blood-display.wifi-dengar").start()
    }

    fun stop() {
        running = false
        mdns?.stop()
        mdns = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        multicast.release()
    }

    private fun listenLoop() {
        val socket = tryBind(USUAL_PORT) ?: tryBind(0)
        if (socket == null) {
            onEvent?.invoke(Event.Trouble("Wi-Fi could not be opened."))
            return
        }
        serverSocket = socket
        port = socket.localPort
        advertise(port)
        onEvent?.invoke(Event.Ready(port))
        acceptLoop(socket)
    }

    private fun tryBind(wanted: Int): SSLServerSocket? {
        return try {
            val ctx = identity.serverContext()
            val socket = ctx.serverSocketFactory.createServerSocket(wanted) as SSLServerSocket
            // Client-auth wajib: sidik sertifikat laptop adalah syarat pemasangan, dan
            // tanpa ini session tidak memiliki peerCertificates sama sekali. Protokol
            // dan cipher suites dibiarkan default (memaksanya membuat Conscrypt Samsung
            // gagal internal sebelum memilih sertifikat untuk klien jaringan).
            socket.needClientAuth = true
            socket
        } catch (e: Exception) {
            Log.w(TAG, "bind $wanted gagal", e)
            null
        }
    }

    private fun acceptLoop(socket: SSLServerSocket) {
        while (running) {
            val client: Socket = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            if (handshakes.incrementAndGet() > HANDSHAKES_AT_ONCE) {
                handshakes.decrementAndGet()
                try {
                    client.close()
                } catch (_: Exception) {
                }
                continue
            }
            executor.execute {
                try {
                    greet(client)
                } finally {
                    handshakes.decrementAndGet()
                }
            }
        }
    }

    private val handshakes = java.util.concurrent.atomic.AtomicInteger(0)

    private fun greet(client: Socket) {
        val ssl = client as? javax.net.ssl.SSLSocket ?: run {
            try {
                client.close()
            } catch (_: Exception) {
            }
            return
        }
        try {
            ssl.soTimeout = HANDSHAKE_TIMEOUT_MS
            // Conscrypt di beberapa perangkat (Samsung) mengembalikan "would block"
            // dari startHandshake() pertama alih-alih menunggu; ulangi sampai selesai
            // atau batas waktu total habis, alih-alih menyerah pada percobaan pertama.
            val deadline = System.nanoTime() + HANDSHAKE_TIMEOUT_MS * 1_000_000L
            var done = false
            while (!done && System.nanoTime() < deadline) {
                try {
                    ssl.startHandshake()
                    done = true
                } catch (e: javax.net.ssl.SSLException) {
                    val message = e.message ?: ""
                    if (message.contains("would block", ignoreCase = true) ||
                        message.contains("Try again", ignoreCase = true) ||
                        e.cause is java.nio.channels.ClosedChannelException
                    ) {
                        Thread.sleep(10)
                    } else {
                        throw e
                    }
                } catch (e: java.net.SocketTimeoutException) {
                    // Reader menunggu data berikutnya; ulangi selama masih dalam batas.
                    if (System.nanoTime() >= deadline) throw e
                }
            }
            if (!done) throw java.net.SocketTimeoutException("jabat tangan TLS tidak selesai")
            ssl.soTimeout = 0
        } catch (e: Exception) {
            Log.i(TAG, "jabat tangan gagal: ${e.message}")
            try {
                ssl.close()
            } catch (_: Exception) {
            }
            return
        }
        val transport = WifiTransport(ssl)
        val print = transport.peerFingerprint
        if (print == null) {
            transport.release()
            return
        }
        onConnection?.invoke(transport, print)
    }

    private fun advertise(boundPort: Int) {
        val advertiser = MdnsAdvertiser(appContext)
        advertiser.onReady = { }
        advertiser.onTrouble = { onEvent?.invoke(Event.Trouble(it)) }
        mdns = advertiser
        advertiser.start(deviceName(), id, boundPort)
    }

    private fun deviceName(): String {
        val name = try {
            android.provider.Settings.Global.getString(
                appContext.contentResolver,
                "device_name",
            )
        } catch (_: Exception) {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL ?: "Android"
    }

    companion object {
        const val USUAL_PORT = 9001

        /** Lebih banyak jabat tangan sekaligus dari ini berarti ada yang membanjiri. */
        private const val HANDSHAKES_AT_ONCE = 8
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val TAG = "BloodDisplay"

        @Suppress("unused")
        private val UNUSED = CountDownLatch(0)
        @Suppress("unused")
        private val UNUSED_TIME = TimeUnit.SECONDS
    }
}

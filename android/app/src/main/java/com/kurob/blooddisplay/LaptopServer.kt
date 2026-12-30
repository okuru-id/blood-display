package com.kurob.blooddisplay

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Menunggu laptop, dan memutar sambungan yang mengirim gambar.
 *
 * Kabel USB sampai ke app lewat adb forward ke soket `Wire.CABLE` di perangkat ini, dan hanya adbd yang
 * dilayani di sana (di iOS lewat 127.0.0.1 yang hanya bisa dicapai dari kabel resmi). Wi-Fi punya
 * pintunya sendiri: selalu bersandi, dan laptop yang belum dipasangkan tidak dilayani. Pasangan
 * `LaptopServer` di iOS.
 */
class LaptopServer(private val context: Context) {
    data class Panel(
        var width: Int = 0,
        var height: Int = 0,
        var scale: Double = 2.0,
        var maximumRate: Int = 60,
    )

    sealed interface Event {
        data object Listening : Event
        data class CannotListen(val why: String) : Event
        data class Playing(val width: Int, val height: Int, val features: LaptopFeatures) : Event
        data class Stopped(val why: String) : Event
        data class Note(val text: String) : Event
        data class Report(val report: StreamStats.Report) : Event
        data class Wifi(val event: WifiListener.Event) : Event
        data class Paired(val name: String) : Event
    }

    /** Dipanggil di utas utama. */
    var onEvent: ((Event) -> Unit)? = null

    /** Dipanggil dari utas pembaca. */
    var onCursor: ((CursorSpot) -> Unit)? = null
    var onCursorPicture: ((CursorPicture) -> Unit)? = null

    /** Diminta sekali tiap laporan: bagaimana penunjuk digambar sejak laporan sebelumnya. */
    var onPointerDrawn: (() -> PointerSmoother.Drawn?)? = null

    /** Dipanggil dari antrean dekode saat gambar perlu didekode. Mengembalikan true bila berhasil. */
    var onDecodePicture: ((ByteArray, Double?, LaptopConnection) -> Boolean)? = null

    /** Dipanggil dari antrean dekode saat pemilik layar berganti. */
    var onResetDecoder: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val queue: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "blood-display.sambungan").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
        }
    private val decoding = Executors.newSingleThreadExecutor { r ->
        Thread(r, "blood-display.dekode").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
    }

    /** Semua keadaan di bawah ini hanya disentuh di `queue`. */
    private var wanted = false
    private var cableSocket: LocalServerSocket? = null
    private val radio = RadioAwake(context.applicationContext)
    private var panel = Panel()
    private val connections = ConcurrentHashMap<LaptopConnection, Boolean>()
    private var reporter: java.util.concurrent.ScheduledFuture<*>? = null
    private var wantsWifi = false
    private var wifi: WifiListener? = null
    private var identity: SecureIdentity? = null
    private var cursorReceiver: CursorReceiver? = null
    private val strangers = HashSet<String>()

    /** Aman dipakai dari utas mana saja. */
    val desk = PairingDesk()
    val laptops = PairedLaptops(context.applicationContext)

    /** Hanya petunjuk supaya laptop menemukan Android yang sama lewat kabel dan Wi-Fi. */
    private val id: String by lazy {
        val prefs = context.applicationContext.getSharedPreferences("blood-display", Context.MODE_PRIVATE)
        prefs.getString("nomor-android", null) ?: run {
            val fresh = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.toHex()
            prefs.edit().putString("nomor-android", fresh).apply()
            fresh
        }
    }

    /** Sambungan yang gambarnya sedang diputar, dibaca dari utas pembaca. */
    private val active = AtomicReference<LaptopConnection?>(null)

    /** Yang menerima sentuhan. Baru berganti sesudah sentuhan lama dilepas. */
    private val inputTarget = AtomicReference<LaptopConnection?>(null)

    /** Hanya disentuh di antrean `decoding`. */
    private var askedForKeyAt = 0.0

    fun start(panel: Panel) {
        queue.execute {
            this.panel = panel
            wanted = true
            if (cableSocket == null) listenCable()
            openWifi()
        }
    }

    fun setWifi(on: Boolean) {
        queue.execute {
            wantsWifi = on
            if (on) {
                openWifi()
                // Lewat kabel laptop jadi tahu Android mana yang bisa dicarinya di jaringan.
                for (connection in connections.keys) {
                    if (connection.isTrusted) connection.send(helloFor(connection))
                }
                return@execute
            }
            closeWifi()
            for (connection in connections.keys) {
                if (connection.isWireless) {
                    connection.close(message = json("type" to "sleeping"))
                }
            }
        }
    }

    /** Memutus dan melupakan satu laptop. */
    fun forget(laptop: PairedLaptops.Laptop) {
        laptops.remove(laptop.print)
        queue.execute {
            for (connection in connections.keys) {
                val print = connection.fingerprint
                if (print != null && print.contentEquals(laptop.print)) {
                    connection.close(message = json("type" to "unpaired"))
                }
            }
        }
    }

    /** Ukuran layar berubah, misalnya karena Android diputar. Laptop menyesuaikan gambarnya. */
    fun update(panel: Panel) {
        queue.execute {
            if (panel == this.panel) return@execute
            this.panel = panel
            for (connection in connections.keys) {
                if (connection.isTrusted) connection.send(helloFor(connection))
            }
        }
    }

    /** Berhenti sebelum Android membekukan app. Laptop diberi tahu, jadi tidak menunggu. */
    fun stop(reason: String) {
        try {
            queue.submit {
                wanted = false
                cableSocket?.let { closeCable(it) }
                cableSocket = null
                closeWifi()
                for (connection in connections.keys) {
                    connection.close(message = json("type" to reason))
                }
            }.get(3, TimeUnit.SECONDS)
        } catch (_: Exception) {
        }
    }

    fun sendInput(message: JSONObject) {
        inputTarget.get()?.send(message)
    }

    /** Mulai sekarang sentuhan dikirim ke laptop yang layarnya sedang tampil. */
    fun directInputToActive() {
        inputTarget.set(active.get())
    }

    /** Hanya dipanggil di `queue`. */
    private fun helloFor(connection: LaptopConnection): JSONObject {
        val message = JSONObject()
        message.put("type", "hello")
        message.put("pv", 3)
        message.put("device", "Android")
        message.put("pixelsWide", panel.width)
        message.put("pixelsHigh", panel.height)
        message.put("scale", panel.scale)
        message.put("displayMaxFrameRate", panel.maximumRate)
        message.put("panel", JSONObject().apply {
            put("pixelsWide", panel.width)
            put("pixelsHigh", panel.height)
            put("scale", panel.scale)
        })
        message.put("videoCaps", org.json.JSONArray().apply {
            put(JSONObject().apply {
                put("codec", "h264")
                put("maxFrameRate", panel.maximumRate)
                put("maxWidth", 3840)
                put("maxHeight", 2160)
                put("maxPixelsPerSecond", 3840L * 2160L * 60L)
            })
        })
        if (wantsWifi || connection.isWireless) {
            message.put("id", id)
        }
        connection.cursorKey?.let { key ->
            cursorReceiver?.let { receiver ->
                message.put("cursorPort", receiver.port)
                message.put("cursorKey", key.base64)
            }
        }
        return message
    }

    private fun openWifi() {
        if (!wanted || !wantsWifi || wifi != null) return
        try {
            val identity =
                this.identity ?: SecureIdentity(context.applicationContext).also { this.identity = it }
            val listener = WifiListener(context.applicationContext, identity, id)
            listener.onEvent = { tell(Event.Wifi(it)) }
            listener.onConnection = { transport, print -> adopt(transport, print) }
            wifi = listener
            cursorReceiver = CursorReceiver { datagram -> cursorArrived(datagram) }
            listener.start()
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi tidak bisa dibuka", e)
            tell(Event.Wifi(WifiListener.Event.Trouble(describeError(e))))
        }
    }

    private fun closeWifi() {
        wifi?.stop()
        wifi = null
        cursorReceiver?.stop()
        cursorReceiver = null
        desk.close()
    }

    /** Jabat tangan TLS sudah selesai, jadi `print` memang milik laptop di ujung sana. */
    private fun adopt(transport: WifiTransport, print: ByteArray) {
        queue.execute {
            val known = laptops.contains(print)
            val open = desk.isOpen
            val strangersCount = connections.keys.count { !it.isTrusted }
            if (!wanted || (!known && strangersCount >= 4)) {
                transport.release()
                return@execute
            }
            val connection =
                LaptopConnection(transport, fingerprint = print.copyOf(), initiallyTrusted = known)
            add(
                connection,
                firstMessage = if (known) {
                    helloFor(connection)
                } else {
                    json("type" to "pairingNeeded", "open" to open)
                },
            )
            if (!known && !open) {
                // Laptop yang menunggu halamannya terbuka bertanya tiap 2 detik; satu catatan cukup.
                val key = print.toHex()
                if (strangers.add(key) && strangers.size <= 20) {
                    tell(Event.Note("a laptop that is not paired tried to connect over Wi-Fi and was refused"))
                }
                connection.close()
            }
        }
    }

    private fun add(connection: LaptopConnection, firstMessage: JSONObject) {
        connection.onMessage = { conn, message -> received(message, conn) }
        connection.onClose = { conn, why -> closed(conn, why) }
        connections[connection] = true
        connection.start(firstMessage)
    }

    private fun cursorArrived(datagram: ByteArray) {
        val connection = active.get() ?: return
        val key = connection.cursorKey ?: return
        val opened = key.open(datagram) ?: return
        if (opened.second) {
            connection.send(json("type" to "cursorAck"))
        }
        val message = Wire.parse(opened.first)
        if (message is LaptopMessage.Cursor) {
            pointerCame(message.spot, connection)
        }
    }

    private fun pointerCame(spot: CursorSpot, connection: LaptopConnection) {
        spot.source = connection
        connection.stats.pointer(spot.sequence)
        onCursor?.invoke(spot)
    }

    private fun listenCable() {
        if (!wanted) return
        val socket = try {
            LocalServerSocket(Wire.CABLE)
        } catch (e: Exception) {
            Log.w(TAG, "soket kabel tidak bisa dibuka", e)
            tell(Event.CannotListen(context.getString(R.string.cable_taken)))
            queue.schedule({
                if (wanted && cableSocket == null) listenCable()
            }, 2, TimeUnit.SECONDS)
            return
        }
        cableSocket = socket
        tell(Event.Listening)
        Thread({
            while (wanted && cableSocket === socket) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                if (!cameFromAdb(client)) {
                    try {
                        client.close()
                    } catch (_: Exception) {
                    }
                    if (!warnedOfApp) {
                        warnedOfApp = true
                        tell(Event.Note(context.getString(R.string.log_cable_refused)))
                    }
                    continue
                }
                val connection =
                    LaptopConnection(CableTransport(client), fingerprint = null, initiallyTrusted = true)
                queue.execute {
                    if (wanted) add(connection, firstMessage = helloFor(connection)) else connection.discard()
                }
            }
        }, "blood-display.kabel-terima").apply { isDaemon = true }.start()
    }

    /** Hanya disentuh di utas penerima kabel. */
    @Volatile
    private var warnedOfApp = false

    /** Kernel yang menyebut siapa lawannya, jadi app lain tidak bisa mengaku sebagai adbd. */
    private fun cameFromAdb(client: LocalSocket): Boolean =
        try {
            Wire.isAdb(client.peerCredentials.uid)
        } catch (_: Exception) {
            false
        }

    /** `close()` saja tidak membangunkan `accept()`, dan namanya tetap terpakai selama itu. */
    private fun closeCable(socket: LocalServerSocket) {
        try {
            Os.shutdown(socket.fileDescriptor, OsConstants.SHUT_RDWR)
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private fun isActive(connection: LaptopConnection): Boolean = active.get() === connection

    /** Berjalan di utas pembaca milik sambungannya. */
    private fun received(message: LaptopMessage, connection: LaptopConnection) {
        if (message is LaptopMessage.Pairing) {
            pair(connection, message.kind, message.round, message.value, message.name)
            return
        }
        // Satu-satunya gerbang: laptop yang belum dipasangkan tidak sampai ke bawah sini.
        if (!connection.isTrusted) {
            connection.close(message = json("type" to "pairFailed", "why" to "order"))
            return
        }
        when (message) {
            is LaptopMessage.Welcome -> connection.features = LaptopFeatures(message.features)
            is LaptopMessage.StreamConfig ->
                takeOver(connection, message.codec, message.width, message.height)
            is LaptopMessage.Video -> {
                if (!isActive(connection)) return
                decoding.execute { play(message.data, message.capturedAt) }
            }
            is LaptopMessage.Cursor -> {
                if (!isActive(connection)) return
                pointerCame(message.spot, connection)
            }
            is LaptopMessage.CursorPictureMsg -> {
                if (isActive(connection)) onCursorPicture?.invoke(message.picture)
            }
            is LaptopMessage.Pong -> connection.stats.pong(message.sent, message.laptop)
            LaptopMessage.Unpair -> {
                val print = connection.fingerprint ?: return
                laptops.remove(print)
                connection.close()
            }
            is LaptopMessage.Pairing -> Unit // sudah ditangani di atas
            is LaptopMessage.Other -> Unit // Protokolnya meminta pesan yang tidak dikenal diabaikan.
        }
    }

    /** Berjalan di utas pembaca milik sambungannya. */
    private fun pair(
        connection: LaptopConnection,
        kind: String,
        round: Int?,
        value: ByteArray?,
        name: String,
    ) {
        val laptopPrint = connection.fingerprint ?: return
        fun fail(why: String) {
            connection.close(message = json("type" to "pairFailed", "why" to why))
        }
        if (kind == "pairStart") {
            if (connection.pairing != null) {
                fail("order")
                return
            }
            val padPrint = identity?.fingerprint ?: return fail("closed")
            val code = desk.begin() ?: return fail("closed")
            val shown = name.filter { it != '\n' && it != '\r' }.take(64)
            connection.pairing = LaptopConnection.PairingState(
                attempt = PairingAttempt(code, laptopPrint, padPrint),
                name = shown.ifEmpty { "Laptop" },
            )
            connection.send(json("type" to "pairReady"))
            return
        }
        val pairing = connection.pairing ?: run {
            fail("order")
            return
        }
        when (val step = pairing.attempt.step(kind, round, value)) {
            is PairingAttempt.Step.Reply -> {
                val message = JSONObject()
                for ((key, text) in step.message) message.put(key, text)
                message.put("i", step.round)
                connection.send(message)
            }
            PairingAttempt.Step.Succeeded -> {
                connection.pairing = null
                laptops.add(laptopPrint, pairing.name)
                desk.ended(succeeded = true)
                val hello = queue.submit<JSONObject> { helloFor(connection) }.get()
                connection.trust(hello)
                tell(Event.Paired(pairing.name))
            }
            is PairingAttempt.Step.Failed -> fail(step.why)
        }
    }

    /** Yang mengumumkan video menjadi pemilik layar. Sambungan yang hanya bertanya tidak mengganggu. */
    private fun takeOver(connection: LaptopConnection, codec: String, width: Int, height: Int) {
        val previous = active.getAndSet(connection)
        if (previous != null && previous !== connection) {
            previous.close(message = json("type" to "replaced"))
        }
        if (previous !== connection) {
            decoding.execute {
                askedForKeyAt = 0.0
                onResetDecoder?.invoke()
            }
        }
        connection.stats.take()
        val features = connection.features
        queue.execute {
            startReporting(connection)
            radio.hold(connection.isWireless)
            tell(Event.Playing(width, height, features))
            if (codec != "h264") {
                tell(Event.Note("the laptop sends $codec, which is not supported yet"))
            }
        }
    }

    /** Berjalan hanya di antrean `decoding`. */
    private fun play(data: ByteArray, capturedAt: Double?) {
        val connection = active.get() ?: return
        val began = StreamStats.now()
        val handler = onDecodePicture
        if (handler == null) return
        val ok = try {
            handler(data, capturedAt, connection)
        } catch (_: Exception) {
            false
        }
        if (ok) {
            connection.stats.decoded(data.size, capturedAt, StreamStats.now() - began)
        } else {
            // Satu permintaan cukup; diulang kalau jawabannya tidak datang.
            if (began - askedForKeyAt > 500) {
                askedForKeyAt = began
                connection.send(json("type" to "kf"))
                tell(Event.Note("asking for a key frame"))
            }
        }
    }

    private fun startReporting(connection: LaptopConnection) {
        reporter?.cancel(false)
        reporter = queue.scheduleAtFixedRate({
            val report = connection.stats.take()
            val message = json(
                "type" to "stats",
                "transport" to if (connection.isWireless) "wifi" else "usb",
            )
            message.put("fps", rounded(report.fps))
            message.put("mbps", rounded(report.mbps))
            report.delay50?.let { message.put("e2e50", rounded(it)) }
            report.delay95?.let { message.put("e2e95", rounded(it)) }
            report.decode50?.let { message.put("dec50", rounded(it)) }
            report.roundTrip?.let { message.put("rtt", rounded(it)) }
            report.udp = connection.cursorKey?.confirmed == true
            message.put("cur", rounded(report.pointers))
            report.pointerGap95?.let { message.put("cur95", rounded(it)) }
            report.drawn = onPointerDrawn?.invoke()
            report.drawn?.let {
                message.put("draw", rounded(it.perSecond))
                message.put("held", rounded(it.heldBack))
                message.put("miss", rounded(it.missed * 100))
            }
            connection.send(message)
            tell(Event.Report(report))
        }, 2, 2, TimeUnit.SECONDS)
    }

    private fun closed(connection: LaptopConnection, why: String) {
        if (connection.pairing != null) desk.ended(succeeded = false)
        if (inputTarget.get() === connection) inputTarget.set(null)
        val wasActive = if (active.get() === connection) {
            active.set(null)
            true
        } else {
            false
        }
        queue.execute {
            connections.remove(connection)
            // Kabel yang dicabut dan Wi-Fi yang menggantikannya datang dari dua utas: yang sudah
            // memutar layar tidak boleh ikut dihentikan.
            if (!wasActive || active.get() != null) return@execute
            reporter?.cancel(false)
            reporter = null
            radio.hold(false)
            tell(Event.Stopped(why))
        }
    }

    /** Rantai penyebab sebuah kegagalan sebagai satu baris, untuk catatan dan layar. */
    private fun describeError(error: Throwable): String {
        val seen = LinkedHashSet<String>()
        var current: Throwable? = error
        while (current != null) {
            val message = current.message?.takeIf { it.isNotBlank() } ?: current.javaClass.simpleName
            seen.add(message)
            current = current.cause
        }
        return seen.joinToString(" -> ").ifEmpty { "Wi-Fi could not be opened." }
    }

    private fun tell(event: Event) {
        main.post { onEvent?.invoke(event) }
    }

    private fun json(vararg pairs: Pair<String, Any>): JSONObject {
        val message = JSONObject()
        for ((key, value) in pairs) message.put(key, value)
        return message
    }

    private fun rounded(value: Double): Double = kotlin.math.round(value * 10) / 10.0

    companion object {
        private const val TAG = "BloodDisplay"
    }
}

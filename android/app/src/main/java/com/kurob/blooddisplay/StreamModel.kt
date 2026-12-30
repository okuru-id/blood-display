package com.kurob.blooddisplay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Surface
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Menghubungkan sambungan laptop dengan tampilan. Pasangan `StreamModel` di iOS.
 */
class StreamModel(
    private val context: Context,
    val log: AppLog,
    val screen: ScreenView,
) {
    sealed interface State {
        data object Starting : State
        data object Waiting : State
        data class Blocked(val why: String) : State
        data class Playing(val width: Int, val height: Int) : State
    }

    /** Dipanggil di utas utama setiap keadaan berubah. */
    @Volatile
    var onStateChange: ((State) -> Unit)? = null

    /** Dipanggil di utas utama untuk angka di pojok. */
    @Volatile
    var onReport: ((StreamStats.Report?) -> Unit)? = null

    /** Dipanggil di utas utama saat pemasangan dibuka/ditutup. */
    @Volatile
    var onPairingCodeChange: ((String?) -> Unit)? = null

    var state: State by mutableStateOf<State>(State.Starting)
        private set

    private fun transitionTo(value: State) {
        state = value
        onStateChange?.invoke(value)
        if (value is State.Playing) stopMeasuring() else if (active.get()) startMeasuring()
    }

    var isInterrupted: Boolean by mutableStateOf(false)
        private set

    var wifiTrouble: String? by mutableStateOf(null)
        private set

    var laptops: List<PairedLaptops.Laptop> by mutableStateOf(emptyList())
        private set

    var pairingCode: String? by mutableStateOf(null)
        private set

    /** Laporan angka terakhir, untuk overlay di pojok layar. */
    var lastReport: StreamStats.Report? by mutableStateOf(null)
        private set

    /** Jumlah baris log saat ini, supaya HomeScreen recompose saat catatan bertambah. */
    var logVersion: Int by mutableStateOf(0)
        private set

    private val prefs = context.applicationContext.getSharedPreferences("blood-display", Context.MODE_PRIVATE)

    var wifiOn: Boolean by mutableStateOf(prefs.getBoolean("wifi", false))
        private set

    /** Nyalakan/matikan Wi-Fi: simpan pilihan, lalu beri tahu server. */
    fun applyWifiOn(value: Boolean) {
        if (wifiOn == value) return
        wifiOn = value
        prefs.edit().putBoolean("wifi", value).apply()
        wifiTrouble = null
        server.setWifi(value)
    }

    var showsNumbers: Boolean by mutableStateOf(prefs.getBoolean("angka", false))
        private set

    fun applyShowsNumbers(value: Boolean) {
        showsNumbers = value
        prefs.edit().putBoolean("angka", value).apply()
    }

    private val server = LaptopServer(context.applicationContext)
    private val pointer = PointerFeed { screen.move(it) }
    private val input = InputSender()
    private val activeFlag = AtomicBoolean(false)
    private val active: AtomicBoolean get() = activeFlag

    private var panel: LaptopServer.Panel? = null
    private var decoder: VideoDecoder? = null
    private var surface: Surface? = null
    private var givingUp: Runnable? = null
    private var resize: Runnable? = null
    private val main = Handler(Looper.getMainLooper())
    private val lock = ReentrantLock()

    init {
        server.onCursor = { spot -> pointer.put(spot) }
        server.onPointerDrawn = { pointer.take() }
        server.onCursorPicture = { picture -> screen.setPointer(picture) }
        input.send = { message -> server.sendInput(message) }
        server.onEvent = { event -> handle(event) }
        server.onResetDecoder = { decoder?.reset() }
        server.onDecodePicture = { data, capturedAt, connection ->
            val activeDecoder = decoder
            if (activeDecoder == null) {
                false
            } else {
                when (activeDecoder.decode(data)) {
                    is VideoDecoder.Result.Picture -> true
                    is VideoDecoder.Result.NeedsKeyFrame -> false
                    VideoDecoder.Result.Nothing -> false
                }
                // Ukuran dari konfigurasi stream sudah memberi tahu; onSize hanya untuk penunjuk.
            }
        }
        laptops = server.laptops.all
        server.laptops.onChange = { list ->
            main.post { laptops = list }
        }
        server.desk.onChange = { code ->
            main.post {
                pairingCode = code
                onPairingCodeChange?.invoke(code)
            }
        }
        screen.onSurfaceReady = { surface ->
            this.surface = surface
            val fresh = VideoDecoder(surface)
            // Ukuran dari streamConfig terakhir, supaya dekoder baru langsung bisa configure.
            val playing = state as? State.Playing
            if (playing != null) {
                fresh.expectedWidth = playing.width
                fresh.expectedHeight = playing.height
            }
            fresh.onSize = { w, h ->
                // Dari utas dekode, sedangkan tampilan hanya boleh diubah di utas utama.
                main.post {
                    screen.setVideoSize(w, h)
                    input.pictureWidth = w.toDouble()
                    input.pictureHeight = h.toDouble()
                }
            }
            // Yang lama menggambar ke permukaan yang sudah tidak ada.
            decoder?.reset()
            decoder = fresh
        }
        screen.onResize = {
            readPanel()
        }
    }

    fun attach(window: Window) {
        window.decorView.post { readPanel() }
    }

    private fun readPanel() {
        val view = screen
        val widthPx = view.width
        val heightPx = view.height
        if (widthPx <= 1 || heightPx <= 1) return
        val density = context.resources.displayMetrics.density
        val maximumRate = try {
            // Refresh maksimum dari mode tampilan; 60 bila gagal.
            val mode = screen.display?.supportedModes?.maxByOrNull { it.refreshRate }
            (mode?.refreshRate?.toInt() ?: 60)
        } catch (_: Exception) {
            60
        }
        val fresh = LaptopServer.Panel(
            width = widthPx,
            height = heightPx,
            scale = density.toDouble(),
            maximumRate = maximumRate,
        )
        val first = panel == null
        if (fresh == panel) return
        panel = fresh
        if (first) {
            startIfPossible()
            return
        }
        resize?.let { main.removeCallbacks(it) }
        val task = Runnable {
            log.add(context.getString(R.string.log_window_now, "${fresh.width}x${fresh.height}"))
            server.update(fresh)
        }
        resize = task
        main.postDelayed(task, 250)
    }

    fun setSurface(surface: Surface?) {
        this.surface = surface
        if (surface == null) {
            decoder?.reset()
            decoder = null
        }
    }

    fun appBecameActive() {
        active.set(true)
        startIfPossible()
        startMeasuring()
    }

    /** Android membekukan app di belakang layar, jadi laptop diberi tahu lebih dulu. */
    fun appWentToBackground() {
        active.set(false)
        stopMeasuring()
        input.reset()
        server.stop("sleeping")
        transitionTo(State.Starting)
        finishPlaying()
    }

    private fun startIfPossible() {
        val current = panel ?: return
        if (!active.get()) return
        server.start(current)
        // Pilihan Wi-Fi yang tersimpan harus diteruskan juga: server memulainya dengan
        // wantsWifi=false, jadi tanpa ini Wi-Fi yang sebelumnya dihidupkan tidak pernah
        // benar-benar dibuka sesudah app diluncurkan ulang.
        if (wifiOn) server.setWifi(true)
    }

    fun openPairing() {
        server.desk.open()
    }

    fun closePairing() {
        server.desk.close()
    }

    /** Halamannya tertutup sendiri kalau waktunya habis. */
    fun checkPairing() {
        server.desk.tick()
    }

    fun forget(laptop: PairedLaptops.Laptop) {
        log.add(context.getString(R.string.log_laptop_removed, laptop.name))
        server.forget(laptop)
    }

    val isPlaying: Boolean get() = state is State.Playing

    private fun handle(event: LaptopServer.Event) {
        when (event) {
            LaptopServer.Event.Listening -> {
                log.add(context.getString(R.string.log_waiting_cable))
                if (!isPlaying) transitionTo(State.Waiting)
            }
            is LaptopServer.Event.CannotListen -> {
                // Dicoba lagi tiap 2 detik; satu catatan cukup, dan layar yang tampil tidak ditutup.
                val told = state as? State.Blocked
                if (!isPlaying && told?.why != event.why) {
                    log.add(event.why)
                    transitionTo(State.Blocked(event.why))
                }
            }
            is LaptopServer.Event.Playing -> {
                log.add(
                    context.getString(
                        R.string.log_receiving,
                        "${event.width}x${event.height}",
                    ),
                )
                screen.setVideoSize(event.width, event.height)
                decoder?.let {
                    it.expectedWidth = event.width
                    it.expectedHeight = event.height
                }
                input.pictureWidth = event.width.toDouble()
                input.pictureHeight = event.height.toDouble()
                input.reset()
                server.directInputToActive()
                input.features = event.features
                screen.input = input
                screen.requestFocus()
                givingUp?.let { main.removeCallbacks(it) }
                isInterrupted = false
                // Halaman utama tertutup layar laptop, jadi kodenya tidak boleh terus berlaku.
                closePairing()
                transitionTo(State.Playing(event.width, event.height))
                screen.keepScreenOn = true
            }
            is LaptopServer.Event.Stopped -> {
                log.add(context.getString(R.string.log_connection_ended, event.why))
                // Sesudah app ke belakang layar, semuanya sudah dibereskan.
                if (!active.get() || !isPlaying) return
                holdLastPicture()
            }
            is LaptopServer.Event.Wifi -> {
                when (val wifi = event.event) {
                    is WifiListener.Event.Ready -> {
                        wifiTrouble = null
                        log.add(context.getString(R.string.log_wifi_ready, wifi.port.toString()))
                    }
                    is WifiListener.Event.Trouble -> {
                        if (wifiTrouble != wifi.why) log.add(wifi.why)
                        wifiTrouble = wifi.why
                    }
                }
            }
            is LaptopServer.Event.Paired -> {
                log.add(context.getString(R.string.log_laptop_paired, event.name))
            }
            is LaptopServer.Event.Note -> {
                log.add(event.text)
            }
            is LaptopServer.Event.Report -> {
                lastReport = event.report
                onReport?.invoke(event.report)
            }
        }
    }

    /** Laptop mencoba lagi dalam sepersekian detik. Selama ini halaman utama tidak ditampilkan. */
    private fun holdLastPicture() {
        isInterrupted = true
        input.reset()
        screen.input = null
        givingUp?.let { main.removeCallbacks(it) }
        val task = Runnable {
            transitionTo(State.Waiting)
            finishPlaying()
        }
        givingUp = task
        main.postDelayed(task, PATIENCE_MS)
    }

    private fun finishPlaying() {
        givingUp?.let { main.removeCallbacks(it) }
        isInterrupted = false
        screen.keepScreenOn = false
        lastReport = null
        onReport?.invoke(null)
        input.reset()
        screen.input = null
        pointer.reset()
        screen.reset()
        decoder?.reset()
    }

    // MARK: Pengukur refresh (hanya di halaman utama, seperti iOS)

    private var measuring = false
    private var measureStartNs = 0L
    private var ticks = 0

    var measuredRate: Double by mutableStateOf(0.0)
        private set

    private val measureRunnable = object : Runnable {
        override fun run() {
            if (!measuring) return
            val now = System.nanoTime()
            if (measureStartNs == 0L) {
                measureStartNs = now
            } else {
                ticks += 1
                val elapsedSeconds = (now - measureStartNs) / 1_000_000_000.0
                if (elapsedSeconds >= 1.0) {
                    measuredRate = ticks / elapsedSeconds
                    ticks = 0
                    measureStartNs = now
                }
            }
            screen.postDelayed(this, 16)
        }
    }

    private fun startMeasuring() {
        if (measuring || isPlaying) return
        measuring = true
        ticks = 0
        measureStartNs = 0L
        screen.post(measureRunnable)
    }

    private fun stopMeasuring() {
        measuring = false
        screen.removeCallbacks(measureRunnable)
    }

    companion object {
        /** Laptop mencoba lagi dalam sepersekian detik: halaman utama tidak ditampilkan. */
        private const val PATIENCE_MS = 4000L
    }
}

/**
 * Meneruskan letak penunjuk ke utas utama. Yang membawa jam laptop (lewat Wi-Fi) diratakan dulu oleh
 * [PointerSmoother] dan digambar di tiap gambar layar. Yang lain (lewat kabel) langsung digambar; kalau
 * antreannya sibuk hanya letak terbaru, yang lama tidak ditumpuk. Pasangan `PointerFeed` di iOS.
 */
class PointerFeed(private val draw: (CursorSpot) -> Unit) {
    private val lock = ReentrantLock()
    private var latest = CursorSpot()
    private var waiting = false
    private var smooth = false
    private val smoother = PointerSmoother()

    /**
     * Tanpa `createAsync`, letak yang datang sesudah sebuah gambar layar dijadwalkan baru diproses
     * sesudah gambar itu, jadi penunjuk tertinggal satu gambar dan geraknya tidak rata.
     */
    private val main = Handler.createAsync(Looper.getMainLooper())

    // Dua ini hanya di utas utama.
    private var ticking = false
    private val tick = Choreographer.FrameCallback { frame(it) }

    fun put(spot: CursorSpot) {
        val arrived = System.nanoTime() / 1e6
        val schedule = lock.withLock {
            // Letak yang disusul letak lebih baru sudah tidak berguna.
            if (spot.sequence != 0L && spot.source == latest.source && spot.sequence <= latest.sequence) {
                false
            } else {
                latest = spot
                smooth = spot.sent > 0
                if (smooth) smoother.put(spot, spot.sent, arrived)
                val wasWaiting = waiting
                waiting = true
                !wasWaiting
            }
        }
        if (!schedule) return
        main.post {
            val (newest, smoothed) = lock.withLock {
                waiting = false
                latest to smooth
            }
            if (!smoothed) {
                draw(newest)
            } else if (!ticking) {
                ticking = true
                Choreographer.getInstance().postFrameCallback(tick)
            }
        }
    }

    private fun frame(nanos: Long) {
        ticking = false
        if (!lock.withLock { smooth }) return
        draw(smoother.at(nanos / 1e6) ?: return)
        if (smoother.isResting) return
        ticking = true
        Choreographer.getInstance().postFrameCallback(tick)
    }

    fun take(): PointerSmoother.Drawn? = smoother.take()

    fun reset() {
        lock.withLock {
            latest = CursorSpot()
            smooth = false
            smoother.reset()
        }
    }
}

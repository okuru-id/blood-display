package com.kurob.blooddisplay

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Angka satu sambungan: gambar per detik, jeda, dan lama dekode. Aman dipakai dari beberapa utas. */
class StreamStats {
    data class Report(
        var fps: Double = 0.0,
        var mbps: Double = 0.0,
        /** Dari gambar diambil di laptop sampai selesai didekode di Android, ms. */
        var delay50: Double? = null,
        var delay95: Double? = null,
        var decode50: Double? = null,
        var roundTrip: Double? = null,
        /** Letak penunjuk per detik, dan jeda antar kedatangannya selama mouse bergerak, ms. */
        var pointers: Double = 0.0,
        var pointerGap50: Double? = null,
        var pointerGap95: Double? = null,
        /** Letak penunjuk datang lewat UDP. */
        var udp: Boolean = false,
        /** Penunjuk yang diratakan: berapa kali digambar, dan berapa lama ditahan. */
        var drawn: PointerSmoother.Drawn? = null,
    )

    private val lock = ReentrantLock()
    private var since = System.currentTimeMillis()
    private var pictures = 0
    private var bytes = 0
    private val delays = ArrayList<Double>()
    private val decodes = ArrayList<Double>()

    private var pointers = 0
    private var lastPointer = 0.0
    private var lastSequence = 0L
    private val pointerGaps = ArrayList<Double>()

    /** Selisih jam laptop dan Android dari ping terakhir, bersama lama bolak-baliknya. */
    private val clocks = ArrayList<Pair<Double, Double>>()

    fun pong(sent: Double, laptop: Double) {
        val received = now()
        val trip = received - sent
        if (trip < 0 || trip >= 5000) return
        lock.withLock {
            clocks.add(trip to (laptop - (sent + received) / 2))
            if (clocks.size > 10) clocks.removeAt(0)
        }
    }

    /** Satu letak penunjuk datang. Yang sama lewat jalan lain, atau yang terlambat, tidak dihitung. */
    fun pointer(sequence: Long, now: Double = System.nanoTime() / 1e6) {
        lock.withLock {
            if (sequence != 0L && sequence <= lastSequence) return
            lastSequence = maxOf(lastSequence, sequence)
            // Lebih lama dari ini berarti tangannya yang berhenti.
            if (lastPointer > 0) {
                val gap = now - lastPointer
                if (gap < 400) pointerGaps.add(gap)
            }
            lastPointer = now
            pointers += 1
        }
    }

    fun decoded(size: Int, capturedAt: Double?, milliseconds: Double) {
        val now = now()
        lock.withLock {
            pictures += 1
            bytes += size
            decodes.add(milliseconds)
            // Ping yang paling cepat kembali paling tahu selisih jamnya.
            if (capturedAt != null) {
                val best = clocks.minByOrNull { it.first }
                if (best != null) delays.add(now + best.second - capturedAt)
            }
        }
    }

    /** Angka sejak laporan sebelumnya. */
    fun take(): Report = lock.withLock {
        val seconds = maxOf((System.currentTimeMillis() - since) / 1000.0, 0.001)
        val report = Report()
        report.fps = pictures / seconds
        report.mbps = bytes * 8.0 / 1_000_000 / seconds
        report.delay50 = percentile(delays, 0.5)
        report.delay95 = percentile(delays, 0.95)
        report.decode50 = percentile(decodes, 0.5)
        report.roundTrip = clocks.minOfOrNull { it.first }
        report.pointers = pointers / seconds
        report.pointerGap50 = percentile(pointerGaps, 0.5)
        report.pointerGap95 = percentile(pointerGaps, 0.95)
        since = System.currentTimeMillis()
        pictures = 0
        pointers = 0
        pointerGaps.clear()
        bytes = 0
        delays.clear()
        decodes.clear()
        report
    }

    companion object {
        fun now(): Double = System.currentTimeMillis().toDouble()

        private fun percentile(values: List<Double>, share: Double): Double? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            return sorted[((sorted.size - 1) * share).toInt()]
        }
    }
}

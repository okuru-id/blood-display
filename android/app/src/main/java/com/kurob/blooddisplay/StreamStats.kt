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
    )

    private val lock = ReentrantLock()
    private var since = System.currentTimeMillis()
    private var pictures = 0
    private var bytes = 0
    private val delays = ArrayList<Double>()
    private val decodes = ArrayList<Double>()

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
        since = System.currentTimeMillis()
        pictures = 0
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

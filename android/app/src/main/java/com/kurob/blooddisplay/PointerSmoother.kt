package com.kurob.blooddisplay

/**
 * Meratakan letak penunjuk yang datang lewat Wi-Fi. Letaknya datang bergerombol, beberapa sekaligus lalu
 * jeda: oleh radio, dan oleh laptop yang sedang menyandi gambar. Kalau digambar begitu datang, geraknya tersendat.
 *
 * Tiap letak membawa jam laptop saat penunjuk ada di sana. Di sini penunjuk diputar ulang menurut jam itu, tertinggal
 * secukupnya supaya letak berikutnya hampir selalu sudah ada, dan di antara dua letak digambar garis lurusnya.
 * Ketertinggalannya mengikuti radio: kecil di jaringan yang tenang, dan paling banyak [MOST_MS].
 *
 * Semua waktu dalam ms. Boleh dipakai dari beberapa utas.
 */
class PointerSmoother {
    private class Sample(val sent: Double, val spot: CursorSpot)

    /** Pekerjaan sejak laporan sebelumnya, selama mouse bergerak. */
    data class Drawn(val perSecond: Double, val heldBack: Double, val missed: Double)

    private val samples = ArrayDeque<Sample>()
    private var source: Any? = null
    private var lastSequence = 0L

    /** Selisih jam Android dan laptop yang terkecil di tiap detik: letak yang paling cepat sampai. */
    private val floors = ArrayDeque<Pair<Long, Double>>()
    private val late = Recent(256)
    private val steps = Recent(256)
    private var puts = 0
    private var wantedLag = 0.0

    private var lag = Double.NaN
    private var lastFrame = Double.NaN
    private var resting = true

    private var frames = 0
    private var misses = 0

    /** Gambar tanpa letak baru. Baru terbukti terlewat kalau ternyata mouse masih bergerak. */
    private var waited = 0
    private var moving = 0.0

    @Synchronized
    fun put(spot: CursorSpot, sent: Double, arrived: Double) {
        if (spot.source !== source) {
            reset()
            source = spot.source
        }
        if (spot.sequence != 0L && spot.sequence <= lastSequence) return
        val last = samples.lastOrNull()
        if (last != null && sent <= last.sent) return
        lastSequence = maxOf(lastSequence, spot.sequence)

        val offset = arrived - sent
        val second = (arrived / 1000).toLong()
        val bucket = floors.lastOrNull()
        if (bucket == null || bucket.first != second) {
            floors.addLast(second to offset)
            while (floors.size > FLOOR_SECONDS) floors.removeFirst()
        } else if (offset < bucket.second) {
            floors[floors.size - 1] = second to offset
        }
        val floor = floors.minOf { it.second }
        late.add(offset - floor)
        if (last != null) {
            val step = sent - last.sent
            if (step < STILL_MS) misses += waited
            waited = 0
            if (step < REST_MS) {
                steps.add(step)
            } else {
                // Mouse tadi diam. Ia baru berangkat sekarang, bukan merayap sejak letak terakhir.
                samples.addLast(Sample(sent - START_MS, last.spot))
            }
        }
        samples.addLast(Sample(sent, spot))
        while (samples.size > MOST_SAMPLES) samples.removeFirst()
        puts += 1
        if (puts <= 32 || puts % 8 == 0) {
            wantedLag = (steps.share(0.9) + late.share(0.97)).coerceIn(LEAST_MS, MOST_MS)
        }
    }

    /** Letak pada satu gambar layar, atau `null` kalau belum ada yang datang. */
    @Synchronized
    fun at(now: Double): CursorSpot? {
        if (samples.isEmpty()) return null
        val target = floors.minOf { it.second } + wantedLag
        val passed = if (lastFrame.isNaN()) 0.0 else now - lastFrame
        lastFrame = now
        val newest = samples.last().sent
        if (lag.isNaN() || (resting && now - target <= newest)) {
            // Penunjuk sedang diam, jadi ketertinggalannya boleh langsung diganti.
            lag = target
            resting = false
        } else {
            // Selama bergerak hanya sedikit demi sedikit, supaya kecepatannya tidak terlihat berubah.
            val most = passed * SLEW
            lag += (target - lag).coerceIn(-most, most)
        }
        val play = now - lag
        while (samples.size > 1 && samples[1].sent <= play) samples.removeFirst()
        if (play - newest > REST_MS) resting = true

        if (!resting && passed > 0 && passed < 400) {
            frames += 1
            moving += passed
            if (play > newest) waited += 1
        }

        val from = samples[0]
        val to = samples.getOrNull(1) ?: return from.spot
        if (play <= from.sent || !from.spot.visible || !to.spot.visible) return from.spot
        val share = (play - from.sent) / (to.sent - from.sent)
        return from.spot.copy(
            x = from.spot.x + (to.spot.x - from.spot.x) * share,
            y = from.spot.y + (to.spot.y - from.spot.y) * share,
        )
    }

    /** Tidak ada lagi yang akan berubah sampai letak berikutnya datang. */
    @get:Synchronized
    val isResting: Boolean get() = resting

    /** Angka sejak panggilan sebelumnya; `null` kalau penunjuk tidak bergerak. */
    @Synchronized
    fun take(): Drawn? {
        val told = if (moving < 100) null else Drawn(frames * 1000 / moving, wantedLag, misses.toDouble() / frames)
        frames = 0
        misses = 0
        moving = 0.0
        return told
    }

    @Synchronized
    fun reset() {
        samples.clear()
        source = null
        lastSequence = 0
        floors.clear()
        late.clear()
        steps.clear()
        puts = 0
        waited = 0
        wantedLag = 0.0
        lag = Double.NaN
        lastFrame = Double.NaN
        resting = true
    }

    /** Angka-angka terakhir saja. */
    private class Recent(size: Int) {
        private val values = DoubleArray(size)
        private var count = 0

        fun add(value: Double) {
            values[count % values.size] = value
            count += 1
        }

        fun clear() {
            count = 0
        }

        fun share(part: Double): Double {
            val n = minOf(count, values.size)
            if (n == 0) return 0.0
            val sorted = values.copyOf(n)
            sorted.sort()
            return sorted[((n - 1) * part).toInt()]
        }
    }

    companion object {
        /** Letak yang lebih jarang dari ini berarti tangannya berhenti. */
        const val REST_MS = 100.0

        /** Laptop mengulang letak terakhir sesudah selama ini tidak ada gerakan. */
        const val STILL_MS = 40.0
        const val START_MS = 8.0
        const val LEAST_MS = 8.0
        const val MOST_MS = 50.0

        /** Jam putar ulang boleh berjalan sebanyak ini lebih cepat atau lebih lambat. */
        const val SLEW = 0.1
        const val FLOOR_SECONDS = 30
        const val MOST_SAMPLES = 128
    }
}

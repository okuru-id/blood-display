package com.kurob.blooddisplay

import kotlin.math.hypot

/**
 * Mengubah jari di layar menjadi penunjuk mouse: ketuk untuk klik, geser satu jari untuk menyeret,
 * dan dua jari untuk scroll. Dipakai selama laptop belum menerima multitouch apa adanya.
 *
 * Tidak menyentuh Android, jadi bisa diuji tanpa perangkat. Pasangan `TouchTranslator` di iOS.
 */
class TouchTranslator {
    data class Position(
        /** Bagian dari lebar dan tinggi gambar, 0 sampai 1. */
        val x: Double,
        val y: Double,
        /** Letak di layar dalam titik, untuk mengukur jarak. */
        val screenX: Double,
        val screenY: Double,
    ) {
        fun distance(to: Position): Double = hypot(screenX - to.screenX, screenY - to.screenY)
    }

    sealed interface Output {
        data class Pointer(val phase: String, val x: Double, val y: Double) : Output

        /** Gerak jari dalam piksel gambar. */
        data class Scroll(val dx: Double, val dy: Double) : Output

        data object ScrollEnded : Output

        /** Dua jari mengetuk: klik kanan. */
        data class SecondaryClick(val x: Double, val y: Double) : Output
    }

    var pictureWidth = 1.0
    var pictureHeight = 1.0

    private sealed interface State {
        data object Idle : State

        /** Satu jari turun, dan belum pasti akan jadi apa. `press` adalah titik yang akan diklik. */
        data class Deciding(val id: Int, val press: Position, val touched: Position) : State

        /** `resting` terisi selama jarinya belum bergerak sejak tombol ditekan. */
        data class Pressing(val id: Int, val last: Position, val resting: Position?) : State

        data class TwoFingers(
            val first: Int,
            val second: Int,
            val center: Position,
            val began: Double,
            val scrolled: Boolean,
        ) : State

        /** Menunggu semua jari diangkat. */
        data object Finishing : State
    }

    private var state: State = State.Idle
    private val fingers = HashMap<Int, Position>()
    private var lastTap: Pair<Position, Double>? = null

    /** Tombol sedang ditunda; panggil `waited` setelah `PATIENCE`. */
    val isDeciding: Boolean get() = state is State.Deciding

    fun began(id: Int, at: Position, time: Double): List<Output> {
        fingers[id] = at
        return when (val s = state) {
            is State.Idle -> {
                state = State.Deciding(id, snapped(at, time), at)
                emptyList()
            }
            is State.Deciding -> {
                val other = fingers[s.id] ?: return emptyList()
                val center = middle(other, at)
                state = State.TwoFingers(s.id, id, center, time, false)
                // Scroll mengenai jendela di bawah penunjuk, jadi penunjuknya dipindah dulu.
                listOf(Output.Pointer("moved", center.x, center.y))
            }
            else -> emptyList()
        }
    }

    /** Semua jari yang bergerak dalam satu kejadian, supaya scroll dihitung sekali. */
    fun moved(changes: List<Pair<Int, Position>>): List<Output> {
        for ((id, position) in changes) {
            if (fingers.containsKey(id)) fingers[id] = position
        }
        return when (val s = state) {
            is State.Deciding -> {
                val now = fingers[s.id] ?: return emptyList()
                if (now.distance(s.touched) <= SLOP) {
                    emptyList()
                } else {
                    state = State.Pressing(s.id, now, null)
                    listOf(
                        Output.Pointer("began", s.press.x, s.press.y),
                        Output.Pointer("moved", now.x, now.y),
                    )
                }
            }
            is State.Pressing -> {
                val now = fingers[s.id] ?: return emptyList()
                if (now == s.last) {
                    emptyList()
                } else if (s.resting != null && now.distance(s.resting) <= TREMOR) {
                    emptyList()
                } else {
                    state = State.Pressing(s.id, now, null)
                    listOf(Output.Pointer("moved", now.x, now.y))
                }
            }
            is State.TwoFingers -> {
                val a = fingers[s.first] ?: return emptyList()
                val b = fingers[s.second] ?: return emptyList()
                val now = middle(a, b)
                if (!s.scrolled && now.distance(s.center) <= SLOP) {
                    emptyList()
                } else {
                    state = s.copy(center = now, scrolled = true)
                    val dx = (now.x - s.center.x) * pictureWidth
                    val dy = (now.y - s.center.y) * pictureHeight
                    if (dx == 0.0 && dy == 0.0) emptyList() else listOf(Output.Scroll(dx, dy))
                }
            }
            else -> emptyList()
        }
    }

    fun ended(id: Int, at: Position, time: Double): List<Output> {
        if (!fingers.containsKey(id)) return emptyList()
        val before = moved(listOf(id to at))
        fingers.remove(id)
        val out = before.toMutableList()
        when (val s = state) {
            is State.Deciding -> if (s.id == id) {
                lastTap = s.press to time
                out += Output.Pointer("began", s.press.x, s.press.y)
                out += Output.Pointer("ended", s.press.x, s.press.y)
                state = State.Idle
            }
            is State.Pressing -> if (s.id == id) {
                if (s.resting != null) lastTap = s.last to time
                out += Output.Pointer("ended", s.last.x, s.last.y)
                state = State.Idle
            }
            is State.TwoFingers -> if (id == s.first || id == s.second) {
                if (s.scrolled) {
                    out += Output.ScrollEnded
                } else if (time - s.began < SECONDARY_TAP_TIME) {
                    out += Output.SecondaryClick(s.center.x, s.center.y)
                }
                state = State.Finishing
            }
            else -> {
            }
        }
        if (fingers.isEmpty()) state = State.Idle
        return out
    }

    /** Android mengambil alih, misalnya untuk isyarat sistem. */
    fun cancelled(): List<Output> {
        val result = when (val s = state) {
            is State.Pressing -> listOf(Output.Pointer("cancelled", s.last.x, s.last.y))
            is State.TwoFingers -> if (s.scrolled) listOf(Output.ScrollEnded) else emptyList()
            else -> emptyList()
        }
        fingers.clear()
        state = State.Idle
        return result
    }

    /** Jari kedua tidak datang: tombolnya ditekan, jadi tekan lama dan seret pelan tetap jalan. */
    fun waited(): List<Output> {
        val s = state as? State.Deciding ?: return emptyList()
        state = State.Pressing(s.id, s.press, s.touched)
        return listOf(Output.Pointer("began", s.press.x, s.press.y))
    }

    /** Ketukan kedua yang meleset sedikit tetap mengenai titik yang sama, supaya jadi klik ganda. */
    private fun snapped(position: Position, time: Double): Position {
        val last = lastTap ?: return position
        if (time - last.second >= DOUBLE_TAP_TIME) return position
        if (position.distance(last.first) >= DOUBLE_TAP_DISTANCE) return position
        return last.first
    }

    private fun middle(a: Position, b: Position): Position = Position(
        x = (a.x + b.x) / 2,
        y = (a.y + b.y) / 2,
        screenX = (a.screenX + b.screenX) / 2,
        screenY = (a.screenY + b.screenY) / 2,
    )

    companion object {
        /** Lama menunggu jari kedua sebelum tombol mouse ditekan. Tanpa ini, scroll selalu diawali klik. */
        const val PATIENCE = 0.07

        /** Jari dianggap diam selama gesernya belum sejauh ini, dalam titik. */
        private const val SLOP = 8.0

        /** Jari yang sudah menekan tidak perlu geser sejauh itu, supaya seret pelan tetap teliti. */
        private const val TREMOR = 3.0
        private const val DOUBLE_TAP_TIME = 0.4
        private const val DOUBLE_TAP_DISTANCE = 30.0
        private const val SECONDARY_TAP_TIME = 0.3
    }
}

package com.kurob.blooddisplay

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Satu percobaan pemasangan dengan kode 6 angka, sisi Android.
 *
 * Skemanya Passkey Entry dari Bluetooth LE Secure Connections, dengan sidik kedua sertifikat TLS
 * sebagai yang diikat. Uraian dan contoh angkanya ada di `ios/protokol-wifi.md` bagian 4.
 * Pasangan `PairingAttempt` di iOS.
 */
class PairingAttempt(
    private val code: Int,
    private val laptopPrint: ByteArray,
    private val padPrint: ByteArray,
) {
    sealed interface Step {
        data class Reply(val message: Map<String, String>, val round: Int) : Step
        data object Succeeded : Step
        data class Failed(val why: String) : Step
    }

    private var round = 0
    private var theirs: ByteArray? = null
    private var nonce = ByteArray(0)

    /** Sekali gagal, tidak ada langkah lain yang diterima. */
    private var failed = false

    fun step(kind: String, given: Int?, value: ByteArray?): Step {
        if (failed) return Step.Failed("order")
        val result = next(kind, given, value)
        if (result is Step.Failed) failed = true
        return result
    }

    private fun next(kind: String, given: Int?, value: ByteArray?): Step {
        val bit = (code ushr round) and 1
        return when (kind) {
            "pairCommit" -> {
                if (round >= ROUNDS || given != round || theirs != null || value == null || value.size != 32) {
                    return Step.Failed("order")
                }
                theirs = value
                nonce = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val mine = promise(PAD, round, bit, laptopPrint, padPrint, nonce)
                Step.Reply(mapOf("type" to "pairCommit", "c" to mine.toHex()), round)
            }
            "pairOpen" -> {
                val promised = theirs
                if (given != round || promised == null || value == null || value.size != 32) {
                    return Step.Failed("order")
                }
                val expected = promise(LAPTOP, round, bit, laptopPrint, padPrint, value)
                if (!same(expected, promised)) return Step.Failed("code")
                val answer = Step.Reply(mapOf("type" to "pairOpen", "n" to nonce.toHex()), round)
                theirs = null
                round += 1
                answer
            }
            "pairDone" -> if (round == ROUNDS) Step.Succeeded else Step.Failed("order")
            else -> Step.Failed("order")
        }
    }

    companion object {
        private const val ROUNDS = 20
        private const val LAPTOP: Byte = 'L'.code.toByte()
        private const val PAD: Byte = 'P'.code.toByte()

        fun promise(
            role: Byte,
            round: Int,
            bit: Int,
            laptop: ByteArray,
            pad: ByteArray,
            nonce: ByteArray,
        ): ByteArray {
            val hash = MessageDigest.getInstance("SHA-256")
            hash.update("ipad-display pair 1".toByteArray(Charsets.US_ASCII))
            hash.update(byteArrayOf(0, role, round.toByte(), bit.toByte()))
            hash.update(laptop)
            hash.update(pad)
            hash.update(nonce)
            return hash.digest()
        }

        /** Lamanya tidak bergantung pada letak bedanya. */
        private fun same(a: ByteArray, b: ByteArray): Boolean {
            if (a.size != b.size) return false
            var diff = 0
            for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
            return diff == 0
        }
    }
}

/**
 * Halaman pemasangan: terbuka sebentar, satu kode untuk satu percobaan, dan tutup sesudah
 * beberapa kali gagal. Dipakai dari utas utama dan utas pembaca. Pasangan `PairingDesk` di iOS.
 */
class PairingDesk {
    /** Dipanggil dari utas mana saja: kode yang harus tampil, atau `null` kalau halamannya tutup. */
    @Volatile
    var onChange: ((String?) -> Unit)? = null

    private val lock = ReentrantLock()
    private var code: Int? = null
    private var untilUptimeMs = 0L
    private var left = 0
    private var busy = false

    val isOpen: Boolean
        get() = lock.withLock { openNow }

    /** Dipanggil dengan `lock` terpegang. */
    private val openNow: Boolean
        get() = code != null && android.os.SystemClock.uptimeMillis() < untilUptimeMs

    fun open() {
        change {
            code = fresh()
            untilUptimeMs = android.os.SystemClock.uptimeMillis() + OPEN_FOR_MS
            left = ATTEMPTS
        }
    }

    fun close() {
        change { code = null }
    }

    /** Menutup kalau waktunya habis. */
    fun tick() {
        val expired = lock.withLock { code != null && !openNow }
        if (expired) close()
    }

    /** Mengambil kode untuk satu percobaan. Kode itu langsung diganti di layar. */
    fun begin(): Int? {
        var taken: Int? = null
        change {
            if (!openNow || busy || left <= 0) return@change
            taken = code
            busy = true
            left -= 1
            code = fresh()
        }
        return taken
    }

    fun ended(succeeded: Boolean) {
        change {
            busy = false
            if (succeeded || left == 0) code = null
        }
    }

    /** Untuk uji, yang tidak bisa membaca kodenya dari layar. */
    @Volatile
    var fixedCode: Int? = null

    private fun fresh(): Int = fixedCode ?: SecureRandom().nextInt(1_000_000)

    private fun change(body: () -> Unit) {
        val shown = lock.withLock {
            body()
            code?.let { "%06d".format(it) }
        }
        onChange?.invoke(shown)
    }

    companion object {
        private const val OPEN_FOR_MS = 180_000L
        private const val ATTEMPTS = 5
    }
}

/** Laptop yang boleh menyambung lewat Wi-Fi, dikenali dari sidik sertifikatnya. */
class PairedLaptops(context: android.content.Context) {
    data class Laptop(val print: ByteArray, val name: String, val since: Long) {
        override fun equals(other: Any?): Boolean =
            other is Laptop && print.contentEquals(other.print) && name == other.name && since == other.since

        override fun hashCode(): Int =
            31 * print.contentHashCode() + name.hashCode() * 17 + since.hashCode()
    }

    /** Dipanggil dari utas mana saja. */
    @Volatile
    var onChange: ((List<Laptop>) -> Unit)? = null

    private val prefs = context.getSharedPreferences("paired", android.content.Context.MODE_PRIVATE)
    private val lock = ReentrantLock()
    private var list: List<Laptop>

    init {
        list = load()
    }

    val all: List<Laptop> get() = lock.withLock { list }

    fun contains(print: ByteArray): Boolean = lock.withLock { list.any { it.print.contentEquals(print) } }

    fun name(print: ByteArray): String? =
        lock.withLock { list.firstOrNull { it.print.contentEquals(print) }?.name }

    fun add(print: ByteArray, name: String) {
        change {
            list = list.filterNot { it.print.contentEquals(print) } +
                Laptop(print.copyOf(), name, System.currentTimeMillis())
        }
    }

    fun remove(print: ByteArray) {
        change { list = list.filterNot { it.print.contentEquals(print) } }
    }

    private fun load(): List<Laptop> {
        val text = prefs.getString(KEY, null) ?: return emptyList()
        val out = ArrayList<Laptop>()
        for (line in text.split("\n")) {
            if (line.isEmpty()) continue
            val parts = line.split(" ", limit = 3)
            if (parts.size < 3) continue
            val print = hexToBytes(parts[0]) ?: continue
            val since = parts[1].toLongOrNull() ?: 0L
            out.add(Laptop(print, parts[2], since))
        }
        return out
    }

    private fun save() {
        val text = list.joinToString("\n") { "${it.print.toHex()} ${it.since} ${it.name}" }
        prefs.edit().putString(KEY, text).apply()
    }

    private fun change(body: () -> Unit) {
        val now = lock.withLock {
            body()
            save()
            list
        }
        onChange?.invoke(now)
    }

    companion object {
        private const val KEY = "laptop-terpasang"
    }
}

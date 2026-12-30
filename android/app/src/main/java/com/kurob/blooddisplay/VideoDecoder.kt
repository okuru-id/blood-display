package com.kurob.blooddisplay

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface

/**
 * Mengubah H.264 Annex B menjadi gambar di permukaan layar. Boleh dipanggil dari utas dekode
 * dan, untuk `reset`, dari utas utama.
 * Pasangan `VideoDecoder` + `VideoOutput` di iOS; di Android dekode langsung ke permukaan.
 */
class VideoDecoder(private val surface: Surface) {
    sealed interface Result {
        /** Gambar sudah diserahkan ke dekoder — ukurannya ada di `onSize`. */
        data object Picture : Result

        /** Tidak ada yang bisa ditampilkan sampai gambar kunci berikutnya datang. */
        data class NeedsKeyFrame(val why: String) : Result

        /** Tidak berisi gambar. */
        data object Nothing : Result
    }

    /** Dipanggil dari utas dekode dengan ukuran gambar, supaya penunjuk bisa ditempatkan. */
    var onSize: ((Int, Int) -> Unit)? = null

    private var codec: MediaCodec? = null
    private var pump: Pump? = null
    private var sps = ByteArray(0)
    private var pps = ByteArray(0)

    /** Ukuran gambar dari `streamConfig` laptop; MediaCodec butuh ukuran bukan nol saat configure. */
    @Volatile
    var expectedWidth = 0
    @Volatile
    var expectedHeight = 0
    /** Sesudah kesalahan, gambar biasa dilewati karena mengacu ke gambar yang hilang. */
    private var waitingForKey = true
    private var failedToMake = false
    private var lastFailedWidth = 0
    private var lastFailedHeight = 0

    @Synchronized
    fun reset() {
        closeCodec()
        sps = ByteArray(0)
        pps = ByteArray(0)
        waitingForKey = true
        failedToMake = false
    }

    @Synchronized
    fun decode(input: ByteArray): Result {
        val slices = java.io.ByteArrayOutputStream()
        var hasKey = false
        var newSps: ByteArray? = null
        var newPps: ByteArray? = null
        for (unit in AnnexB.units(input)) {
            val first = unit.firstOrNull() ?: continue
            when (first.toInt() and 0x1F) {
                7 -> newSps = unit
                8 -> newPps = unit
                1, 5 -> {
                    if ((first.toInt() and 0x1F) == 5) hasKey = true
                    slices.write(0)
                    slices.write(0)
                    slices.write(0)
                    slices.write(1)
                    slices.write(unit)
                }
                else -> {
                }
            }
        }
        if (newSps != null && newPps != null && (!newSps.contentEquals(sps) || !newPps.contentEquals(pps))) {
            sps = newSps
            pps = newPps
            closeCodec()
            waitingForKey = true
            failedToMake = false
        }
        val sliceBytes = slices.toByteArray()
        if (sliceBytes.isEmpty()) return Result.Nothing
        if (hasKey) waitingForKey = false
        if (waitingForKey) {
            return Result.NeedsKeyFrame("an ordinary frame came before the key frame")
        }
        if (sps.isEmpty() || pps.isEmpty()) {
            return Result.NeedsKeyFrame("the video description cannot be read")
        }
        ensureCodec()
        val active = codec ?: return Result.NeedsKeyFrame("the decoder could not be made")
        if (failedToMake) return Result.NeedsKeyFrame("the decoder could not be made")
        return try {
            queueInput(active, sliceBytes)
        } catch (e: Exception) {
            closeCodec()
            waitingForKey = true
            Result.NeedsKeyFrame("decoding failed (${e.message ?: e.javaClass.simpleName})")
        }
    }

    /**
     * Mengambil gambar yang selesai didekode begitu ada, di utasnya sendiri. Kalau menunggu gambar
     * berikutnya masuk, tiap gambar tampil terlambat satu gambar, dan yang terakhir tidak tampil.
     */
    private inner class Pump(private val active: MediaCodec) : Thread("blood-display.tampil") {
        @Volatile
        var running = true

        init {
            isDaemon = true
            priority = MAX_PRIORITY
        }

        override fun run() {
            val info = MediaCodec.BufferInfo()
            while (running) {
                try {
                    val idx = active.dequeueOutputBuffer(info, 20_000)
                    if (idx >= 0) {
                        // Waktunya sudah lewat, jadi gambar ini tampil di giliran layar berikutnya.
                        active.releaseOutputBuffer(idx, System.nanoTime())
                    } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        readSize(active.outputFormat)
                    }
                } catch (_: Exception) {
                    // Dekodernya rusak atau sudah dihentikan; `decode` yang mengurus gantinya.
                    break
                }
            }
        }
    }

    private fun readSize(format: MediaFormat) {
        // Banyak dekoder membulatkan ukurannya ke kelipatan 16, dan bagian yang terlihat ada di `crop`.
        val cropped = format.containsKey("crop-right") && format.containsKey("crop-left") &&
            format.containsKey("crop-bottom") && format.containsKey("crop-top")
        val w = if (cropped) format.getInteger("crop-right") - format.getInteger("crop-left") + 1 else format.getInteger(MediaFormat.KEY_WIDTH, 0)
        val h = if (cropped) format.getInteger("crop-bottom") - format.getInteger("crop-top") + 1 else format.getInteger(MediaFormat.KEY_HEIGHT, 0)
        if (w > 0 && h > 0) onSize?.invoke(w, h)
    }

    private fun queueInput(active: MediaCodec, picture: ByteArray): Result {
        val time = System.nanoTime() / 1000
        var sent = 0
        var tries = 0
        while (sent < picture.size) {
            val idx = active.dequeueInputBuffer(10_000)
            if (idx < 0) {
                tries += 1
                check(tries < 64) { "input queue stuck" }
                continue
            }
            val buffer = checkNotNull(active.getInputBuffer(idx)) { "no input buffer" }
            buffer.clear()
            val take = minOf(buffer.remaining(), picture.size - sent)
            check(take > 0) { "empty input buffer" }
            buffer.put(picture, sent, take)
            sent += take
            // Tanpa tanda ini dekoder mengira tiap potongan sebuah gambar utuh.
            val flags = if (sent < picture.size) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0
            active.queueInputBuffer(idx, 0, take, time, flags)
        }
        return Result.Picture
    }

    private fun ensureCodec() {
        if (codec != null) return
        val w = expectedWidth
        val h = expectedHeight
        if (w <= 0 || h <= 0) {
            // Belum tahu ukurannya: jangan configure dengan 0x0 (BAD_VALUE). Tunggu
            // streamConfig berikutnya; gambar ini dilewati dan kf akan diminta lagi.
            failedToMake = true
            return
        }
        if (failedToMake) {
            // Dekoder terakhir gagal dibuat (misalnya OMX.Exynos menolak konfigurasi ini).
            // Jangan membuat instance baru untuk setiap gambar — itu hanya mengulang
            // kegagalan yang sama; coba lagi hanya bila ukuran yang diharapkan berubah.
            if (w == lastFailedWidth && h == lastFailedHeight) return
            failedToMake = false
        }
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h)
            // Parameter set sebagai csd dengan awalan kode 4 byte: beberapa dekoder
            // perangkat keras (Exynos) menolak csd tanpa start code.
            format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(withStartCode(sps)))
            format.setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(withStartCode(pps)))
            // Batas ukuran satu gambar terkompresi, dihitung seperti di ExoPlayer: gambar kunci muat utuh.
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(w * h * 3 / 4, 1_000_000))
            val created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            created.configure(format, surface, null, 0)
            created.start()
            codec = created
            pump = Pump(created).also { it.start() }
            failedToMake = false
            // Ukuran dari konfigurasi streamConfig sudah diketahui pemanggil; format keluaran
            // akan mengonfirmasikan lewat onSize.
        } catch (e: Exception) {
            failedToMake = true
            lastFailedWidth = w
            lastFailedHeight = h
            codec = null
        }
    }

    private fun withStartCode(unit: ByteArray): ByteArray {
        if (unit.size >= 4 && unit[0] == 0.toByte() && unit[1] == 0.toByte() &&
            unit[2] == 0.toByte() && unit[3] == 1.toByte()
        ) {
            return unit
        }
        val out = ByteArray(unit.size + 4)
        out[3] = 1
        unit.copyInto(out, 4)
        return out
    }

    private fun closeCodec() {
        val active = codec ?: return
        codec = null
        pump?.let {
            it.running = false
            try {
                it.join(300)
            } catch (_: InterruptedException) {
            }
        }
        pump = null
        try {
            active.stop()
        } catch (_: Exception) {
        }
        try {
            active.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        /** Nama dekoder H.264 yang dipilih MediaCodec, untuk catatan. */
        fun decoderName(): String? = try {
            @Suppress("DEPRECATION")
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .firstOrNull { !it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
                ?.name
        } catch (_: Exception) {
            null
        }
    }
}

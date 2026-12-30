package com.kurob.blooddisplay

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface

/**
 * Mengubah H.264 Annex B menjadi gambar di permukaan layar. Semua panggilan harus dari satu utas.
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
    private var sps = ByteArray(0)
    private var pps = ByteArray(0)
    private var width = 0
    private var height = 0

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

    fun reset() {
        closeCodec()
        sps = ByteArray(0)
        pps = ByteArray(0)
        width = 0
        height = 0
        waitingForKey = true
        failedToMake = false
    }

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

    fun releaseOutput() {
        val active = codec ?: return
        try {
            while (true) {
                val idx = active.dequeueOutputBuffer(info, 0)
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (idx >= 0) {
                    val now = System.nanoTime() / 1000
                    active.releaseOutputBuffer(idx, now)
                }
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    readSize(active)
                }
            }
        } catch (_: Exception) {
        }
    }

    private val info = MediaCodec.BufferInfo()

    private fun readSize(active: MediaCodec) {
        try {
            val format = active.outputFormat
            val w = format.getInteger(MediaFormat.KEY_WIDTH, 0)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT, 0)
            if ((w != width || h != height) && w > 0 && h > 0) {
                width = w
                height = h
                onSize?.invoke(w, h)
            }
        } catch (_: Exception) {
        }
    }

    private fun queueInput(active: MediaCodec, sliceBytes: ByteArray): Result {
        drainOutput(active)
        var remaining = sliceBytes
        var guard = 0
        while (remaining.isNotEmpty()) {
            guard += 1
            if (guard > 64) {
                closeCodec()
                waitingForKey = true
                return Result.NeedsKeyFrame("decoding failed (input queue stuck)")
            }
            val idx = active.dequeueInputBuffer(10_000)
            if (idx < 0) {
                drainOutput(active)
                continue
            }
            val buffer = active.getInputBuffer(idx) ?: break
            val take = minOf(buffer.remaining(), remaining.size)
            if (take <= 0) {
                drainOutput(active)
                continue
            }
            buffer.clear()
            buffer.put(remaining, 0, take)
            active.queueInputBuffer(idx, 0, take, System.nanoTime() / 1000, 0)
            remaining = remaining.copyOfRange(take, remaining.size)
            drainOutput(active)
        }
        return Result.Picture
    }

    private fun drainOutput(active: MediaCodec) {
        try {
            while (true) {
                val idx = active.dequeueOutputBuffer(info, 0)
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    readSize(active)
                    continue
                }
                if (idx >= 0) {
                    active.releaseOutputBuffer(idx, System.nanoTime() / 1000)
                }
            }
        } catch (_: Exception) {
        }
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
            val created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            created.configure(format, surface, null, 0)
            created.start()
            codec = created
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

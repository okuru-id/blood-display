package com.kurob.blooddisplay

import java.io.ByteArrayOutputStream

/**
 * Potongan-potongan NAL Annex B dan tulis ulang awalan 3 byte menjadi 4 byte, matriks seperti
 * loop pemotongan di `VideoDecoder` iOS. Murni, jadi bisa diuji tanpa perangkat.
 */
object AnnexB {
    /** Potongan di antara kode awal `00 00 01`, yang juga boleh ditulis `00 00 00 01`. */
    fun units(data: ByteArray): List<ByteArray> {
        val found = ArrayList<ByteArray>()
        var start = -1
        var i = 0
        val count = data.size
        fun close(end: Int) {
            if (start < 0) return
            var last = end
            while (last > start && data[last - 1] == 0.toByte()) last -= 1
            if (last > start) found.add(data.copyOfRange(start, last))
        }
        while (i + 2 < count) {
            if (data[i + 2].toInt() and 0xFF > 1) {
                i += 3
            } else if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
                close(i)
                start = i + 3
                i += 3
            } else {
                i += 1
            }
        }
        close(count)
        return found
    }

    /** Menulis ulang setiap awalan kode menjadi 4 byte (`00 00 00 01`). */
    fun toFourByteStartCodes(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + 16)
        for (unit in units(data)) {
            out.write(0)
            out.write(0)
            out.write(0)
            out.write(1)
            out.write(unit)
        }
        return out.toByteArray()
    }
}

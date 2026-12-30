package com.kurob.blooddisplay

import org.json.JSONObject

/** Letak penunjuk mouse, sebagai bagian dari lebar dan tinggi gambar (0 sampai 1). */
data class CursorSpot(
    var x: Double = 0.0,
    var y: Double = 0.0,
    var visible: Boolean = false,
    /** Nomor urut; 0 berarti tidak dinomori. */
    var sequence: Long = 0,
    /** Sambungan asalnya. Nomor urut hanya bisa dibandingkan di sambungan yang sama. */
    var source: Any? = null,
    /** Jam laptop saat penunjuk ada di sini, ms. Hanya lewat Wi-Fi; 0 berarti tidak disebut. */
    var sent: Double = 0.0,
)

/** Gambar penunjuk mouse. Ukuran dan titik tunjuknya juga berupa bagian, bukan piksel. */
data class CursorPicture(
    val png: ByteArray,
    val width: Double,
    val height: Double,
    val anchorX: Double,
    val anchorY: Double,
)

/** Satu pesan dari laptop. */
sealed interface LaptopMessage {
    /** Gambar H.264 dalam bentuk Annex B, dan jam laptop (ms) saat gambarnya diambil. */
    data class Video(val data: ByteArray, val capturedAt: Double?) : LaptopMessage

    /** Salam laptop, bersama kemampuan tambahan yang diterimanya. */
    data class Welcome(val features: List<String>) : LaptopMessage

    data class StreamConfig(val codec: String, val width: Int, val height: Int) : LaptopMessage

    data class Cursor(val spot: CursorSpot) : LaptopMessage

    data class CursorPictureMsg(val picture: CursorPicture) : LaptopMessage

    /** Jawaban ping: jam Android yang dulu dikirim, dan jam laptop saat menjawab, keduanya ms. */
    data class Pong(val sent: Double, val laptop: Double) : LaptopMessage

    /** Pemasangan laptop lewat Wi-Fi: `pairStart` dan lanjutannya. */
    data class Pairing(
        val kind: String,
        val round: Int?,
        val value: ByteArray?,
        val name: String,
    ) : LaptopMessage

    /** Laptop dihapus dari daftar atas permintaannya sendiri. */
    data object Unpair : LaptopMessage

    data class Other(val kind: String) : LaptopMessage
}

/**
 * Bentuk data di sambungan: panjang 4 byte big-endian, lalu isinya. Isi berupa JSON, atau video
 * yang boleh didahului JSON kecil berisi waktu. Video selalu mengandung byte nol dan JSON tidak pernah.
 */
object Wire {
    /**
     * Soket abstrak yang dituju laptop lewat `adb forward`. Bukan port TCP: port bisa disambungi app
     * mana pun di Android ini, sedangkan di soket ini terlihat siapa yang menyambung (`isAdb`).
     */
    const val CABLE: String = "com.kurob.blooddisplay"

    /** Kabel hanya boleh datang dari adbd, yang berjalan sebagai shell, atau root di Android untuk pengembang. */
    fun isAdb(uid: Int): Boolean = uid == 2000 || uid == 0

    /** Satu gambar kunci ukuran penuh jauh di bawah ini. Lebih besar berarti datanya kacau. */
    const val LARGEST_FRAME: Int = 16 * 1024 * 1024

    fun frame(message: JSONObject): ByteArray {
        val body = message.toString().toByteArray(Charsets.UTF_8)
        val out = ByteArray(4 + body.size)
        out[0] = (body.size ushr 24).toByte()
        out[1] = (body.size ushr 16).toByte()
        out[2] = (body.size ushr 8).toByte()
        out[3] = body.size.toByte()
        body.copyInto(out, 4)
        return out
    }

    fun parse(payload: ByteArray): LaptopMessage {
        val zero = payload.indexOfFirst { it == 0.toByte() }
        if (zero < 0) return parseJson(payload)
        val stamp = if (zero == 0) null else objectFrom(payload, 0, zero)
        return LaptopMessage.Video(
            payload.copyOfRange(zero, payload.size),
            stamp?.let { number(it, "cap") },
        )
    }

    private fun parseJson(data: ByteArray): LaptopMessage {
        val message = objectFrom(data, 0, data.size) ?: return LaptopMessage.Other("?")
        val kind = message.optString("type", "")
        if (kind.isEmpty()) return LaptopMessage.Other("?")
        return when (kind) {
            "welcome" -> LaptopMessage.Welcome(
                message.optJSONArray("features")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
            )
            "streamConfig" -> LaptopMessage.StreamConfig(
                codec = message.optString("codec", "h264"),
                width = clamp(number(message, "width") ?: 0.0, 0.0, 16384.0).toInt(),
                height = clamp(number(message, "height") ?: 0.0, 0.0, 16384.0).toInt(),
            )
            "cursor" -> {
                val spot = CursorSpot()
                spot.visible = (number(message, "v") ?: 1.0) != 0.0
                spot.x = clamp(number(message, "x") ?: 0.0, 0.0, 1.0)
                spot.y = clamp(number(message, "y") ?: 0.0, 0.0, 1.0)
                spot.sequence = clamp(number(message, "s") ?: 0.0, 0.0, 1e15).toLong()
                spot.sent = clamp(number(message, "t") ?: 0.0, 0.0, 1e15)
                LaptopMessage.Cursor(spot)
            }
            "cursorImg" -> {
                val text = message.optString("png", "")
                val png = try {
                    java.util.Base64.getMimeDecoder().decode(text)
                } catch (_: IllegalArgumentException) {
                    return LaptopMessage.Other(kind)
                }
                LaptopMessage.CursorPictureMsg(
                    CursorPicture(
                        png = png,
                        width = clamp(number(message, "nw") ?: 0.0, 0.0, 1.0),
                        height = clamp(number(message, "nh") ?: 0.0, 0.0, 1.0),
                        anchorX = clamp(number(message, "ax") ?: 0.0, 0.0, 1.0),
                        anchorY = clamp(number(message, "ay") ?: 0.0, 0.0, 1.0),
                    ),
                )
            }
            "pong" -> {
                val sent = number(message, "t") ?: return LaptopMessage.Other(kind)
                val laptop = number(message, "mt") ?: return LaptopMessage.Other(kind)
                LaptopMessage.Pong(sent, laptop)
            }
            "pairStart", "pairCommit", "pairOpen", "pairDone", "pairFailed" -> {
                val valueText = when {
                    message.has("c") -> message.optString("c", "")
                    message.has("n") -> message.optString("n", "")
                    else -> null
                }
                LaptopMessage.Pairing(
                    kind = kind,
                    round = if (message.has("i")) number(message, "i")?.toInt() else null,
                    value = valueText?.let { hexToBytes(it) },
                    name = message.optString("name", ""),
                )
            }
            "unpair" -> LaptopMessage.Unpair
            else -> LaptopMessage.Other(kind)
        }
    }

    private fun objectFrom(data: ByteArray, offset: Int, end: Int): JSONObject? =
        try {
            JSONObject(String(data, offset, end - offset, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }

    private fun number(message: JSONObject, key: String): Double? {
        if (!message.has(key) || message.isNull(key)) return null
        val v = message.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun clamp(value: Double, low: Double, high: Double): Double =
        value.coerceIn(low, high)
}

/** Angka heksadesimal kecil menjadi byte; `null` untuk yang bukan heksadesimal. */
fun hexToBytes(hex: String): ByteArray? {
    if (hex.length % 2 != 0) return null
    val out = ByteArray(hex.length / 2)
    for (i in out.indices) {
        val high = digit(hex[2 * i].code) ?: return null
        val low = digit(hex[2 * i + 1].code) ?: return null
        out[i] = ((high shl 4) or low).toByte()
    }
    return out
}

private fun digit(c: Int): Int? = when (c) {
    in 0x30..0x39 -> c - 0x30
    in 0x61..0x66 -> c - 0x61 + 10
    else -> null
}

fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[2 * i] = digits[v ushr 4]
        out[2 * i + 1] = digits[v and 0xF]
    }
    return String(out)
}

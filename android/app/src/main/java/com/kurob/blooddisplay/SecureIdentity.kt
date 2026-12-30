package com.kurob.blooddisplay

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Sertifikat Android ini: dibuat sekali, ditandatangani sendiri, kunci P-256 disimpan sebagai
 * berkas privat app. Pasangan `PadIdentity` di iOS.
 *
 * Kuncinya sengaja **bukan** kunci AndroidKeyStore: di Samsung/Android 15, kunci hardware
 * AndroidKeyStore gagal dipakai sebagai identitas server TLS dalam dua bentuk berbeda —
 * pembuatan kuncinya ditolak (INCOMPATIBLE_DIGEST tanpa setDigests), penyimpanannya ke
 * keystore BKS melempar NPE, dan X509KeyManager kustom tidak pernah dipanggil Conscrypt
 * untuk klien jaringan (NO_CERTIFICATE_SET). Kunci perangkat lunak ini berfungsi di semua
 * jalur itu, dan keamanannya setara untuk tujuan ini: laptop juga menyimpan kuncinya
 * sebagai berkas mode 0600 (`~/.config/ipad-display/wifi/laptop.pem`).
 *
 * Laptop tidak memeriksa nama atau penerbitnya, hanya sidiknya — SHA-256 dari DER
 * sertifikatnya — yang dicatat saat dipasangkan.
 */
class SecureIdentity(context: Context) {
    /** Sertifikat buatan sendiri sebagai DER. */
    val certificateDer: ByteArray

    private val privateKey: PrivateKey

    /** Sidik sertifikat: SHA-256 atas DER-nya. */
    val fingerprint: ByteArray

    init {
        val keyFile = File(context.filesDir, "wifi-key.der")
        val certFile = File(context.filesDir, "wifi-cert.der")
        val pair = loadOrCreateKeyPair(keyFile, certFile)
        privateKey = pair.private
        if (!certFile.exists() || certFile.length() == 0L) {
            certFile.writeBytes(CertificateBuilder.build(pair.public, pair.private))
        }
        certificateDer = certFile.readBytes()
        fingerprint = MessageDigest.getInstance("SHA-256").digest(certificateDer)
    }

    /**
     * SSLContext server yang memakai identitas ini. Versinya tidak dibatasi di sini, karena memaksanya
     * membuat Conscrypt di Samsung gagal (lihat `WifiListener`). Laptop yang menolak di bawah TLS 1.3.
     */
    fun serverContext(): SSLContext {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        ks.setKeyEntry(ALIAS, privateKey, CharArray(0), arrayOf(x509(certificateDer)))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, CharArray(0))
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, arrayOf(TRUST_ALL), SecureRandom())
        return ctx
    }

    /** Sidik sertifikat lawan: SHA-256 atas DER-nya. */
    companion object {
        const val ALIAS = "com.kurob.blooddisplay.wifi"

        fun fingerprintOf(certificate: X509Certificate): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded)

        fun x509(der: ByteArray): X509Certificate =
            CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate

        fun ecdsaSha256(): Signature = Signature.getInstance("SHA256withECDSA")

        /** Menerima sertifikat laptop apa adanya; sidiknya diperiksa sesudah jabat tangan. */
        val TRUST_ALL: TrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }

    private fun loadOrCreateKeyPair(keyFile: File, certFile: File): KeyPair {
        if (keyFile.exists() && keyFile.length() > 0) {
            try {
                return loadKeyPair(keyFile, certFile)
            } catch (_: Exception) {
                // Berkas kunci rusak sebagian: buat baru (pemasangan lama memang harus diulang).
            }
        }
        val generated = generateKeyPair()
        keyFile.writeBytes(generated.private.encoded)
        return generated
    }

    private fun loadKeyPair(keyFile: File, certFile: File): KeyPair {
        val privateBytes = keyFile.readBytes()
        val privateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(privateBytes))
        // Kunci publiknya tidak disimpan terpisah: ambil dari sertifikat yang ada,
        // karena laptop hanya memeriksa sidik sertifikat itu.
        val certDer = certFile.readBytes()
        val publicKey = x509(certDer).publicKey
        return KeyPair(publicKey, privateKey)
    }

    private fun generateKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        return generator.generateKeyPair()
    }
}

/**
 * Sertifikat X.509 paling sederhana (RFC 5280) dalam DER — sama seperti `Certificate` di
 * `PadIdentity.swift`: subjek `CN=Blood Display`, masa berlaku 2026 sampai 2099, kunci P-256.
 */
internal object CertificateBuilder {
    private val ECDSA_WITH_SHA256 =
        byteArrayOf(0x06, 0x08, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D.toByte(), 0x04, 0x03, 0x02)
    private val EC_PUBLIC_KEY =
        byteArrayOf(0x06, 0x07, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D.toByte(), 0x02, 0x01)
    private val P256 =
        byteArrayOf(0x06, 0x08, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D.toByte(), 0x03, 0x01, 0x07)
    private val COMMON_NAME = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)

    fun build(publicKey: PublicKey, privateKey: PrivateKey): ByteArray {
        val point = uncompressedPoint(publicKey)
        val serial = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val body = body("Blood Display", serial, point)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(body)
        val signature = signer.sign()
        return signed(body, signature)
    }

    private fun body(name: String, serialIn: ByteArray, point: ByteArray): ByteArray {
        val title = sequence(wrap(0x31, sequence(COMMON_NAME + wrap(0x0C, name.toByteArray(Charsets.UTF_8)))))
        // Nomor seri harus positif: bit teratasnya dimatikan, dan bit berikutnya dihidupkan supaya
        // tidak ada nol di depan.
        val number = serialIn.copyOf()
        number[0] = ((number[0].toInt() and 0x7F) or 0x40).toByte()
        val validity = sequence(
            wrap(0x17, "260101000000Z".toByteArray(Charsets.UTF_8)) +
                wrap(0x18, "20991231235959Z".toByteArray(Charsets.UTF_8)),
        )
        val key = sequence(sequence(EC_PUBLIC_KEY + P256) + bits(point))
        return sequence(
            wrap(0xA0, wrap(0x02, byteArrayOf(2))) + wrap(0x02, number) +
                sequence(ECDSA_WITH_SHA256) + title + validity + title + key,
        )
    }

    private fun signed(body: ByteArray, signature: ByteArray): ByteArray =
        sequence(body + sequence(ECDSA_WITH_SHA256) + bits(signature))

    private fun uncompressedPoint(publicKey: PublicKey): ByteArray {
        val ec = publicKey as? ECPublicKey
            ?: throw IllegalArgumentException("kunci publik bukan EC")
        val w = ec.w
        val x = fixed32(w.affineX.toByteArray())
        val y = fixed32(w.affineY.toByteArray())
        return byteArrayOf(0x04) + x + y
    }

    /** BigInteger ke 32 byte big-endian, membuang nol di depan dari tanda. */
    private fun fixed32(bytes: ByteArray): ByteArray {
        val out = ByteArray(32)
        val src = if (bytes.size > 32 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
        val copy = minOf(32, src.size)
        System.arraycopy(src, src.size - copy, out, 32 - copy, copy)
        return out
    }

    private fun sequence(content: ByteArray): ByteArray = wrap(0x30, content)
    private fun bits(content: ByteArray): ByteArray = wrap(0x03, byteArrayOf(0) + content)

    private fun wrap(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        when {
            content.size < 128 -> out.write(content.size)
            content.size < 256 -> {
                out.write(0x81)
                out.write(content.size)
            }
            else -> {
                out.write(0x82)
                out.write((content.size ushr 8) and 0xFF)
                out.write(content.size and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }
}

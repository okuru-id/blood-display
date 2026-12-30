package com.kurob.blooddisplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    /** Contoh dari `ios/protokol-wifi.md` bagian 4. */
    @Test
    fun promiseMatchesTheDocumentedExample() {
        val laptop = ByteArray(32) { 0x11 }
        val pad = ByteArray(32) { 0x22 }
        val nonce = ByteArray(32) { 0x33 }
        assertEquals(
            "d1f1bfb2701aa6a3de01c207b83267ca049c5c990018813222f31f3b7ecb5377",
            PairingAttempt.promise('L'.code.toByte(), 0, 0, laptop, pad, nonce).toHex(),
        )
        assertEquals(
            "02e750726c98e365d7c82831e0a33672c5f7f35af7abc67a4bc39886d0c1e96c",
            PairingAttempt.promise('P'.code.toByte(), 0, 0, laptop, pad, nonce).toHex(),
        )
        // Round 6 of code 123456 is bit 1.
        assertEquals(
            "4d854d56e5094913df17f3d872351244996468e2a5086258b4d52afb72f97341",
            PairingAttempt.promise('L'.code.toByte(), 6, 1, laptop, pad, nonce).toHex(),
        )
        assertEquals(
            "1ecc29afe4e7400d696cb8d1c5771dcfc73559f01081d160ed96a931eacc5027",
            PairingAttempt.promise('P'.code.toByte(), 19, 0, laptop, pad, nonce).toHex(),
        )
    }

    @Test
    fun attemptSucceedsWithMatchingCommits() {
        val laptop = ByteArray(32) { 0x11 }
        val pad = ByteArray(32) { 0x22 }
        val code = 123456
        val attempt = PairingAttempt(code, laptop, pad)
        val laptopAttempt = LaptopSimulator(code, laptop, pad)
        for (round in 0 until 20) {
            val commit = laptopAttempt.commit(round)
            val reply = attempt.step("pairCommit", round, hexToBytes(commit)) as PairingAttempt.Step.Reply
            assertEquals(round, reply.round)
            laptopAttempt.notePadPromise(round, reply.message["c"]!!)
            val openReply = attempt.step(
                "pairOpen",
                round,
                laptopAttempt.nonceFor(round),
            ) as PairingAttempt.Step.Reply
            assertEquals("pairOpen", openReply.message["type"])
            assertTrue(laptopAttempt.verify(round, hexToBytes(openReply.message["n"]!!)!!))
        }
        assertEquals(PairingAttempt.Step.Succeeded, attempt.step("pairDone", 20, null))
    }

    @Test
    fun attemptFailsOnWrongCode() {
        val laptop = ByteArray(32) { 0x11 }
        val pad = ByteArray(32) { 0x22 }
        val attempt = PairingAttempt(123456, laptop, pad)
        val wrong = LaptopSimulator(999999, laptop, pad)
        val reply = attempt.step(
            "pairCommit",
            0,
            hexToBytes(wrong.commit(0)),
        ) as PairingAttempt.Step.Reply
        assertEquals("pairCommit", reply.message["type"])
        val result = attempt.step("pairOpen", 0, wrong.nonceFor(0))
        assertTrue(result is PairingAttempt.Step.Failed)
        assertEquals("code", (result as PairingAttempt.Step.Failed).why)
    }

    /** Sisi laptop dari skema yang sama, untuk pengujian. */
    private class LaptopSimulator(
        private val code: Int,
        private val laptop: ByteArray,
        private val pad: ByteArray,
    ) {
        private val nonces = Array(20) { ByteArray(32) { 0x33 } }
        private val padPromises = arrayOfNulls<String>(20)

        fun commit(round: Int): String {
            val bit = (code ushr round) and 1
            return PairingAttempt.promise('L'.code.toByte(), round, bit, laptop, pad, nonces[round]).toHex()
        }

        fun nonceFor(round: Int): ByteArray = nonces[round]

        /** Catat janji yang dikirim pad, lalu cocokkan dengan nonce yang akhirnya dibuka. */
        fun notePadPromise(round: Int, promiseHex: String) {
            padPromises[round] = promiseHex
        }

        fun verify(round: Int, padNonce: ByteArray): Boolean {
            val bit = (code ushr round) and 1
            val expected = PairingAttempt.promise('P'.code.toByte(), round, bit, laptop, pad, padNonce).toHex()
            return expected == padPromises[round]
        }
    }
}

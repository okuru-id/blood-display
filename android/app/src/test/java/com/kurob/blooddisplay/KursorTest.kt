package com.kurob.blooddisplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KursorTest {
    /** Datagram yang sama diperiksa di laptop: "cursor datagrams seal with AES for Android". */
    private val sealed = "00000000000000079b4f676667727cc0e63c9a5d403bc34606401ad58e0c905f8d5f40617421c08de1"

    @Test
    fun opensWhatTheLaptopSeals() {
        val key = CursorKey(ByteArray(32) { it.toByte() })
        val datagram = hexToBytes(sealed)!!
        val opened = key.open(datagram)
        assertEquals("{\"type\":\"cursor\"}", String(opened!!.first))
        assertTrue(opened.second)
        assertTrue(key.confirmed)
        // Yang sama untuk kedua kalinya tidak berlaku.
        assertNull(key.open(datagram))
    }

    @Test
    fun refusesWhatWasChanged() {
        val key = CursorKey(ByteArray(32) { it.toByte() })
        val datagram = hexToBytes(sealed)!!
        datagram[12] = (datagram[12] + 1).toByte()
        assertNull(key.open(datagram))
        assertFalse(key.confirmed)
        assertNotNull(key.open(hexToBytes(sealed)!!))
    }

    @Test
    fun onlyAdbIsTheCable() {
        assertTrue(Wire.isAdb(2000) && Wire.isAdb(0))
        assertFalse(Wire.isAdb(10123) || Wire.isAdb(1000) || Wire.isAdb(-1))
    }

    @Test
    fun pointerNumbers() {
        val stats = StreamStats()
        stats.pointer(1, 1000.0)
        stats.pointer(2, 1010.0)
        stats.pointer(2, 1011.0) // juga lewat TCP
        stats.pointer(3, 1130.0) // radio sempat tidur
        stats.pointer(4, 5000.0) // tangannya berhenti
        val report = stats.take()
        assertEquals(10.0, report.pointerGap50!!, 0.01)
        assertTrue(report.pointers > 0)
        assertNull(stats.take().pointerGap50)
    }
}

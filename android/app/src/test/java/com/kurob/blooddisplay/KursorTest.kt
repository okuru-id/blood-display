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

    /** Mouse yang bergerak rata, 120 letak per detik, diantar radio dengan jeda acak dan bergerombol. */
    private fun deliveries(seconds: Double, random: java.util.Random): List<Pair<Double, CursorSpot>> {
        val out = ArrayList<Pair<Double, CursorSpot>>()
        var free = 0.0
        for (i in 0 until (seconds * 120).toInt()) {
            val sent = 5_000 + i * 1000.0 / 120
            // Sesekali radio menahan semuanya sampai 30 ms, lalu melepasnya sekaligus.
            if (random.nextDouble() < 0.06) free = maxOf(free, sent + 10 + random.nextDouble() * 20)
            val arrived = maxOf(sent + 2 + random.nextDouble() * 3, free)
            free = maxOf(free, arrived)
            out.add(arrived + CLOCKS to CursorSpot(i * 0.0005, 0.5, true, i + 1L, "laptop", sent))
        }
        return out
    }

    /** Letak yang tampil di tiap gambar layar 60 Hz, sesudah detik pertama. */
    private fun shown(list: List<Pair<Double, CursorSpot>>, put: (CursorSpot, Double) -> Unit, at: (Double) -> Double): List<Double> {
        val out = ArrayList<Double>()
        var next = 0
        var now = list[0].first
        while (now < list.last().first) {
            while (next < list.size && list[next].first <= now) {
                put(list[next].second, list[next].first)
                next += 1
            }
            val x = at(now)
            if (now > list[0].first + 1000) out.add(x)
            now += 1000.0 / 60
        }
        while (next < list.size) put(list[next].second, list[next++].first)
        return out
    }

    private fun unevenness(places: List<Double>): Double {
        val steps = places.zipWithNext { a, b -> b - a }
        val mean = steps.average()
        return Math.sqrt(steps.sumOf { (it - mean) * (it - mean) } / steps.size) / mean
    }

    @Test
    fun smoothsWhatTheRadioBunches() {
        val list = deliveries(10.0, java.util.Random(7))
        var direct = 0.0
        val before = unevenness(shown(list, { spot, _ -> direct = spot.x }, { direct }))
        val smoother = PointerSmoother()
        val places = shown(list, { spot, at -> smoother.put(spot, spot.sent, at) }, { smoother.at(it)!!.x })
        val after = unevenness(places)
        println("tidak rata: langsung $before, diratakan $after, ${smoother.take()}")
        assertTrue("langsung $before, diratakan $after", after < before / 4 && after < 0.12)
        assertTrue(places.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun smoothingStaysCloseAndArrives() {
        val smoother = PointerSmoother()
        val list = deliveries(3.0, java.util.Random(3))
        var worst = 0.0
        shown(list, { spot, at -> smoother.put(spot, spot.sent, at) }) { now ->
            val x = smoother.at(now)!!.x
            val true_ = (now - CLOCKS - 5_000) / 1000 * 120 * 0.0005
            if (now > list[0].first + 1000) worst = maxOf(worst, (true_ - x) / (120 * 0.0005) * 1000)
            x
        }
        assertTrue("tertinggal $worst ms", worst < 65)
        // Mouse berhenti: penunjuk sampai tepat di letak terakhir, lalu tidak ada lagi yang digambar.
        val end = list.last().first
        for (i in 1..20) smoother.at(end + i * 1000.0 / 60)
        assertEquals(list.last().second.x, smoother.at(end + 350)!!.x, 1e-9)
        assertTrue(smoother.isResting)
        // Berangkat lagi: tidak merayap sejak ia berhenti, dan yang disembunyikan langsung hilang.
        val sent = list.last().second.sent + 1000
        smoother.put(CursorSpot(0.9, 0.5, true, 9000, "laptop", sent), sent, sent + CLOCKS + 2)
        assertEquals(list.last().second.x, smoother.at(sent + CLOCKS + 3)!!.x, 1e-9)
        assertEquals(0.9, smoother.at(sent + CLOCKS + 70)!!.x, 1e-9)
        smoother.put(CursorSpot(0.0, 0.0, false, 9001, "laptop", sent + 20), sent + 20, sent + CLOCKS + 72)
        assertFalse(smoother.at(sent + CLOCKS + 90)!!.visible)
    }

    @Test
    fun readsTheLaptopsClock() {
        val message = Wire.parse("{\"type\":\"cursor\",\"x\":0.5,\"y\":0.5,\"v\":1,\"s\":7,\"t\":12.3}".toByteArray()) as LaptopMessage.Cursor
        assertEquals(12.3, message.spot.sent, 1e-9)
    }

    private companion object {
        /** Jam laptop dan Android tidak ada hubungannya. */
        const val CLOCKS = 777_000.0
    }
}

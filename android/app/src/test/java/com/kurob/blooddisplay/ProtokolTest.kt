package com.kurob.blooddisplay

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtokolTest {
    @Test
    fun frameIsLengthPrefixed() {
        val frame = Wire.frame(JSONObject().apply {
            put("type", "hello")
            put("device", "Android")
        })
        val length = ((frame[0].toInt() and 0xFF) shl 24) or
            ((frame[1].toInt() and 0xFF) shl 16) or
            ((frame[2].toInt() and 0xFF) shl 8) or
            (frame[3].toInt() and 0xFF)
        assertEquals(frame.size - 4, length)
        val parsed = Wire.parse(frame.copyOfRange(4, frame.size))
        assertTrue(parsed is LaptopMessage.Other)
        assertEquals("hello", (parsed as LaptopMessage.Other).kind)
    }

    @Test
    fun videoWithTimestamp() {
        val stamp = JSONObject().apply { put("cap", 1234.5) }.toString().toByteArray()
        val video = byteArrayOf(0, 0, 0, 1, 0x67, 0x42)
        val payload = stamp + video
        val message = Wire.parse(payload)
        assertTrue(message is LaptopMessage.Video)
        val v = message as LaptopMessage.Video
        assertEquals(1234.5, v.capturedAt!!, 0.001)
        assertArrayEquals(video, v.data)
    }

    @Test
    fun welcomeFeatures() {
        val json = JSONObject().apply {
            put("type", "welcome")
            put("features", org.json.JSONArray(listOf("multitouch", "keys")))
        }
        val message = Wire.parse(json.toString().toByteArray())
        assertTrue(message is LaptopMessage.Welcome)
        val features = LaptopFeatures((message as LaptopMessage.Welcome).features)
        assertTrue(features.multitouch)
        assertTrue(features.keys)
    }
}

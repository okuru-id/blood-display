package com.kurob.blooddisplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchTranslatorTest {
    private fun pos(x: Double, y: Double) = TouchTranslator.Position(x, y, x * 1000, y * 1000)

    @Test
    fun tapIsClick() {
        val t = TouchTranslator()
        assertTrue(t.began(0, pos(0.5, 0.5), 1.0).isEmpty())
        val out = t.ended(0, pos(0.5, 0.5), 1.1)
        assertEquals(2, out.size)
        assertEquals(TouchTranslator.Output.Pointer("began", 0.5, 0.5), out[0])
        assertEquals(TouchTranslator.Output.Pointer("ended", 0.5, 0.5), out[1])
    }

    @Test
    fun dragBeyondSlopPresses() {
        val t = TouchTranslator()
        t.began(0, pos(0.5, 0.5), 1.0)
        val out = t.moved(listOf(0 to pos(0.6, 0.5)))
        assertEquals(2, out.size)
        assertTrue(out[0] is TouchTranslator.Output.Pointer)
        assertEquals("began", (out[0] as TouchTranslator.Output.Pointer).phase)
        assertEquals("moved", (out[1] as TouchTranslator.Output.Pointer).phase)
    }

    @Test
    fun twoFingerTapIsRightClick() {
        val t = TouchTranslator()
        t.began(0, pos(0.4, 0.5), 1.0)
        t.began(1, pos(0.6, 0.5), 1.05)
        val out = t.ended(0, pos(0.4, 0.5), 1.1)
        assertTrue(out.any { it is TouchTranslator.Output.SecondaryClick })
    }

    @Test
    fun doubleTapSnapsToFirstTap() {
        val t = TouchTranslator()
        t.began(0, pos(0.5, 0.5), 1.0)
        t.ended(0, pos(0.5, 0.5), 1.05)
        t.began(1, pos(0.51, 0.5), 1.2)
        val out = t.ended(1, pos(0.51, 0.5), 1.25)
        assertEquals(TouchTranslator.Output.Pointer("began", 0.5, 0.5), out[0])
    }
}

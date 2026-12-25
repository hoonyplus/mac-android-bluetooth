package com.hoonyplus.macble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HidKeyMapTest {

    @Test
    fun lowercaseAndUppercaseLetters() {
        val plan = HidKeyMap.textToStrokes("Hi")
        assertEquals(2, plan.strokes.size)
        assertEquals(0, plan.skippedCount)
        // H = Shift + h(0x0B)
        assertEquals(HidModifier.SHIFT, plan.strokes[0].modifier)
        assertEquals(0x0B, plan.strokes[0].keyCode)
        // i = 0x0C
        assertEquals(HidModifier.NONE, plan.strokes[1].modifier)
        assertEquals(0x0C, plan.strokes[1].keyCode)
    }

    @Test
    fun digitsAndShiftedSymbols() {
        val plan = HidKeyMap.textToStrokes("19 0!?")
        assertEquals(0, plan.skippedCount)
        assertEquals(listOf(0x1E, 0x26, HidKeyMap.KEY_SPACE, 0x27).toList(), plan.strokes.take(4).map { it.keyCode })
        assertEquals(HidModifier.SHIFT, plan.strokes[4].modifier)
        assertEquals(0x1E, plan.strokes[4].keyCode) // '!' = Shift + 1
        assertEquals(HidModifier.SHIFT, plan.strokes[5].modifier)
        assertEquals(0x38, plan.strokes[5].keyCode) // '?' = Shift + /
    }

    @Test
    fun newlineTabAndCrLf() {
        val plan = HidKeyMap.textToStrokes("a\n\tb\r\n")
        assertEquals(listOf(0x04, HidKeyMap.KEY_ENTER, HidKeyMap.KEY_TAB, 0x05, HidKeyMap.KEY_ENTER), plan.strokes.map { it.keyCode })
        assertEquals(0, plan.skippedCount)
    }

    @Test
    fun koreanIsSkippedAndCounted() {
        val plan = HidKeyMap.textToStrokes("한글ab")
        assertEquals(2, plan.strokes.size)
        assertEquals(2, plan.skippedCount)
        assertEquals("한글", plan.skippedChars)
    }

    @Test
    fun shortcuts() {
        assertEquals(KeyStroke(HidModifier.GUI, 0x0E), HidKeyMap.parseShortcut("CMD+K"))
        assertEquals(KeyStroke(HidModifier.CTRL, 0x06), HidKeyMap.parseShortcut("CTRL+C"))
        assertEquals(KeyStroke(HidModifier.GUI or HidModifier.SHIFT, 0x1D), HidKeyMap.parseShortcut("CMD+SHIFT+Z"))
        assertEquals(KeyStroke(HidModifier.GUI, HidKeyMap.KEY_SPACE), HidKeyMap.parseShortcut("CMD+SPACE"))
        assertEquals(KeyStroke(HidModifier.GUI, HidKeyMap.KEY_TAB), HidKeyMap.parseShortcut("cmd+tab"))
        assertEquals(KeyStroke(HidModifier.NONE, HidKeyMap.KEY_ESC), HidKeyMap.parseShortcut("ESC"))
        assertEquals(KeyStroke(HidModifier.ALT, HidKeyMap.KEY_LEFT), HidKeyMap.parseShortcut("OPT+LEFT"))
        assertNull(HidKeyMap.parseShortcut("NOPE+K"))
    }

    @Test
    fun reportLayout() {
        val report = HidKeyMap.reportFor(HidModifier.SHIFT, 0x04)
        assertArrayEquals(byteArrayOf(0x02, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00), report)
    }

    @Test
    fun descriptorIsStandardBootKeyboard() {
        val d = HidDescriptor.REPORT_DESCRIPTOR
        assertEquals(0x05, d.first().toInt() and 0xFF)
        assertEquals(0xC0, d.last().toInt() and 0xFF)
        assertEquals(8, HidKeyMap.reportFor(0, 0).size)
        assertTrue(d.size > 40)
    }
}

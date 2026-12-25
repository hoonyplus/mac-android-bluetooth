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

    @Test
    fun descriptorDeclaresReportId1ForAppleHosts() {
        assertEquals(1, HidDescriptor.REPORT_ID)
        val d = HidDescriptor.REPORT_DESCRIPTOR
        // Collection(Application) 바로 뒤에 Report ID 1 (0x85, 0x01)
        assertEquals(0x85, d[6].toInt() and 0xFF)
        assertEquals(0x01, d[7].toInt() and 0xFF)
        // Report ID 글로벌 항목(0x85)은 디스크립터 전체에서 이 하나뿐
        var count = 0
        var i = 0
        while (i < d.size - 1) {
            if ((d[i].toInt() and 0xFF) == 0x85) {
                count++
                assertEquals(0x01, d[i + 1].toInt() and 0xFF)
                i += 2
            } else {
                i++
            }
        }
        assertEquals(1, count)
        // LED Output(0x91)이 Key 입력(세 번째 0x81)보다 앞에 온다 — iOS 검증 디스크립터 순서
        val firstOutput = d.indexOfFirst { (it.toInt() and 0xFF) == 0x91 }
        val inputOpcodes = d.indices.filter { (d[it].toInt() and 0xFF) == 0x81 }
        assertEquals(3, inputOpcodes.size)
        assertTrue(firstOutput in 1 until inputOpcodes[2])
        // Key 배열: Logical Maximum(0x25) 0x65, Usage Maximum(0x29) 0x65
        val logicalMax65 = d.indices.count { (d[it].toInt() and 0xFF) == 0x25 && (d[it + 1].toInt() and 0xFF) == 0x65 }
        val usageMax65 = d.indices.count { (d[it].toInt() and 0xFF) == 0x29 && (d[it + 1].toInt() and 0xFF) == 0x65 }
        assertEquals(1, logicalMax65)
        assertEquals(1, usageMax65)
        // Report ID 제외 데이터 길이는 그대로 8바이트
        assertEquals(8, HidDescriptor.REPORT_SIZE)
        assertEquals(8, HidKeyMap.reportFor(0, 0).size)
    }

    @Test
    fun sdpSubclassAndQosMatchReferenceValues() {
        // HIDDeviceSubclass: SUBCLASS1_KEYBOARD = 0x40 (키보드 전용)
        assertEquals(0x40, HidDescriptor.SDP_SUBCLASS.toInt() and 0xFF)
        // AOSP CtsVerifier / macOS·iOS 검증 사례(hid-barcode-scanner) 표준 outQos 값
        assertEquals(1, HidDescriptor.QOS_SERVICE_BEST_EFFORT) // SERVICE_BEST_EFFORT
        assertEquals(800, HidDescriptor.QOS_TOKEN_RATE)
        assertEquals(9, HidDescriptor.QOS_TOKEN_BUCKET_SIZE)
        assertEquals(0, HidDescriptor.QOS_PEAK_BANDWIDTH)
        assertEquals(11250, HidDescriptor.QOS_LATENCY)
        assertEquals(-1, HidDescriptor.QOS_DELAY_VARIATION_MAX) // BluetoothHidDeviceAppQosSettings.MAX
    }
}

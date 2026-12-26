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
    fun unsupportedCharsAreSkippedAndCounted() {
        val plan = HidKeyMap.textToStrokes("ab😀cd")
        assertEquals(4, plan.strokes.size)
        // 이모지는 서로게이트 쌍(2 char)이라 두 글자로 센다.
        assertEquals(2, plan.skippedCount)
        assertEquals("😀", plan.skippedChars)
    }

    // ── 한글 두벌식 (v0.2.6) ─────────────────────────────────────

    @Test
    fun koreanHangulIsTypedWithTwoSetLayout() {
        // 한 = ㅎ(g) ㅏ(k) ㄴ(s), 글 = ㄱ(r) ㅡ(m) ㄹ(f)
        val plan = HidKeyMap.textToStrokes("한글")
        assertEquals(0, plan.skippedCount)
        assertEquals("gksrmf", layoutKeys(plan))
    }

    @Test
    fun koreanCompoundFinals() {
        // 값 = ㄱ(r) ㅏ(k) ㅄ(q t)
        assertEquals("rkqt", layoutKeys(HidKeyMap.textToStrokes("값")))
        // 닭 = ㄷ(e) ㅏ(k) ㄺ(f r)
        assertEquals("ekfr", layoutKeys(HidKeyMap.textToStrokes("닭")))
        // 읽 = ㅇ(d) ㅣ(l) ㄺ(f r)
        assertEquals("dlfr", layoutKeys(HidKeyMap.textToStrokes("읽")))
        // 괜찮 = ㄱ(r) ㅙ(h o) ㄴ(s) / ㅊ(c) ㅏ(k) ㄶ(s g)
        assertEquals("rhoscksg", layoutKeys(HidKeyMap.textToStrokes("괜찮")))
        // 뷁 = ㅂ(q) ㅞ(n p) ㄺ(f r)
        assertEquals("qnpfr", layoutKeys(HidKeyMap.textToStrokes("뷁")))
    }

    @Test
    fun koreanDoubleConsonantsAndShiftVowels() {
        // 깎 = Shift+ㄱ(R) ㅏ(k) Shift+ㄱ(R)
        assertEquals("RkR", layoutKeys(HidKeyMap.textToStrokes("깎")))
        // 예 = ㅇ(d) Shift+ㅔ(P)
        assertEquals("dP", layoutKeys(HidKeyMap.textToStrokes("예")))
        // 얘 = ㅇ(d) Shift+ㅐ(O)
        assertEquals("dO", layoutKeys(HidKeyMap.textToStrokes("얘")))
        // 왜 = ㅇ(d) ㅙ(h o), 위 = ㅇ(d) ㅟ(n l), 의 = ㅇ(d) ㅢ(m l)
        assertEquals("dho", layoutKeys(HidKeyMap.textToStrokes("왜")))
        assertEquals("dnl", layoutKeys(HidKeyMap.textToStrokes("위")))
        assertEquals("dml", layoutKeys(HidKeyMap.textToStrokes("의")))
        // Shift 조합은 HID 수정키 SHIFT 비트로 전송된다.
        val strokes = HidKeyMap.textToStrokes("깎").strokes
        assertEquals(HidModifier.SHIFT, strokes[0].modifier)
        assertEquals(0x15, strokes[0].keyCode) // r
        assertEquals(HidModifier.NONE, strokes[1].modifier)
    }

    @Test
    fun koreanStandaloneJamoAndMixedText() {
        // 호환 자모 단독: ㅋㅋ = z z, ㅏ = k
        assertEquals("zz", layoutKeys(HidKeyMap.textToStrokes("ㅋㅋ")))
        assertEquals("k", layoutKeys(HidKeyMap.textToStrokes("ㅏ")))
        // 한글 + 영문 혼합: 한(글) 6타 + ab 2타, 건너뜀 0
        val plan = HidKeyMap.textToStrokes("한글ab")
        assertEquals(8, plan.strokes.size)
        assertEquals(0, plan.skippedCount)
        assertEquals("gksrmfab", layoutKeys(plan))
        // 경계: "간ㅏ" 는 기계적으로 ㄱㅏㄴ + ㅏ = rksk (IME 조합 결과는 입력 소스 규칙에 따른다)
        assertEquals("rksk", layoutKeys(HidKeyMap.textToStrokes("간ㅏ")))
    }

    // ── ASCII 직접 매핑 (v0.3.0, !unlock 전용) ─────────────────

    @Test
    fun asciiDirectMappingUsesUsLayoutOnly() {
        // 대문자 = Shift + 소문자 키, 숫자·기호 = US 배열 그대로
        val plan = HidKeyMap.asciiDirectStrokes("Ab3!")
        assertEquals(0, plan.skippedCount)
        assertEquals(4, plan.strokes.size)
        assertEquals(KeyStroke(HidModifier.SHIFT, 0x04), plan.strokes[0]) // A = Shift+a
        assertEquals(KeyStroke(HidModifier.NONE, 0x05), plan.strokes[1])  // b
        assertEquals(KeyStroke(HidModifier.NONE, 0x20), plan.strokes[2])  // 3
        assertEquals(KeyStroke(HidModifier.SHIFT, 0x1E), plan.strokes[3]) // ! = Shift+1
    }

    @Test
    fun asciiDirectMappingSkipsNonAsciiAndControlChars() {
        // 한글·줄바꿈·탭은 직접 매핑하지 않고 건너뛴다(두벌식 변환·Enter 변환 없음)
        val plan = HidKeyMap.asciiDirectStrokes("a한\n\tb")
        assertEquals(2, plan.strokes.size)
        assertEquals(3, plan.skippedCount)
        assertEquals(KeyStroke(HidModifier.NONE, 0x04), plan.strokes[0])
        assertEquals(KeyStroke(HidModifier.NONE, 0x05), plan.strokes[1])
        // 모든 스트로크에 Ctrl·Alt·GUI 가 없음 → Ctrl+Space 입력 소스 전환이 끼어들 수 없다
        assertTrue(plan.strokes.all { (it.modifier and (HidModifier.CTRL or HidModifier.ALT or HidModifier.GUI)) == 0 })
    }

    @Test
    fun supportsAsciiDirectMatchesPrintableAsciiTable() {
        assertTrue(HidKeyMap.supportsAsciiDirect('a'))
        assertTrue(HidKeyMap.supportsAsciiDirect('Z'))
        assertTrue(HidKeyMap.supportsAsciiDirect('9'))
        assertTrue(HidKeyMap.supportsAsciiDirect('!'))
        assertTrue(HidKeyMap.supportsAsciiDirect(' '))
        assertTrue(!HidKeyMap.supportsAsciiDirect('한'))
        assertTrue(!HidKeyMap.supportsAsciiDirect('\n'))
        assertTrue(!HidKeyMap.supportsAsciiDirect('\t'))
        assertTrue(!HidKeyMap.supportsAsciiDirect('\u0000'))
    }

    private fun layoutKeys(plan: TypingPlan): String {
        val sb = StringBuilder()
        for (s in plan.strokes) {
            val ch = ('a' + (s.keyCode - 0x04))
            sb.append(if ((s.modifier and HidModifier.SHIFT) != 0) ch.uppercaseChar() else ch)
        }
        return sb.toString()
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
        // v0.2.9: 수정키 이름 단독은 키 코드 0 인 수정키 탭
        assertEquals(KeyStroke(HidModifier.SHIFT, 0), HidKeyMap.parseShortcut("SHIFT"))
        assertNull(HidKeyMap.parseShortcut("NOPE"))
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

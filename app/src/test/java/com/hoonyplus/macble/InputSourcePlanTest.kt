package com.hoonyplus.macble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InputSourcePlanTest {

    // ── 구간 나누기 ──────────────────────────────────────────────

    @Test
    fun hangulOnlyIsOneHangulRun() {
        val runs = InputSourceSegmenter.segment("한글 테스트")
        assertEquals(1, runs.size)
        assertEquals(InputSourceKind.HANGUL, runs[0].kind)
        assertEquals("한글 테스트", runs[0].text)
    }

    @Test
    fun asciiOnlyIsOneAsciiRun() {
        val runs = InputSourceSegmenter.segment("Hello World 123!")
        assertEquals(1, runs.size)
        assertEquals(InputSourceKind.ASCII, runs[0].kind)
        assertEquals("Hello World 123!", runs[0].text)
    }

    @Test
    fun mixedSentenceSplitsIntoThreeRunsWithSpaceAttachedToPrevious() {
        // "한글 abc 한글": 공백은 앞 구간에 붙는다 → [한글 ] [abc ] [한글]
        val runs = InputSourceSegmenter.segment("한글 abc 한글")
        assertEquals(3, runs.size)
        assertEquals(InputSourceKind.HANGUL, runs[0].kind)
        assertEquals("한글 ", runs[0].text)
        assertEquals(InputSourceKind.ASCII, runs[1].kind)
        assertEquals("abc ", runs[1].text)
        assertEquals(InputSourceKind.HANGUL, runs[2].kind)
        assertEquals("한글", runs[2].text)
    }

    @Test
    fun digitsAndSymbolsAreAsciiAndLeadingSpaceJoinsNextRun() {
        // 숫자·기호는 ASCII(영문) 구간.
        val runs = InputSourceSegmenter.segment("가123(테스트)")
        assertEquals(
            listOf(
                InputSourceKind.HANGUL to "가",
                InputSourceKind.ASCII to "123(",
                InputSourceKind.HANGUL to "테스트",
                InputSourceKind.ASCII to ")"
            ),
            runs.map { it.kind to it.text }
        )
        // 맨 앞 공백은 뒤의 첫 구간에 붙는다.
        val leading = InputSourceSegmenter.segment(" 한글")
        assertEquals(1, leading.size)
        assertEquals(InputSourceKind.HANGUL, leading[0].kind)
        assertEquals(" 한글", leading[0].text)
    }

    @Test
    fun newlineAndUnsupportedCharsAttachToPreviousRun() {
        // 줄바꿈·이모지는 입력 소스와 무관한 중립 문자 → 앞 구간에 붙는다.
        val runs = InputSourceSegmenter.segment("한글\nabc")
        assertEquals(2, runs.size)
        assertEquals("한글\n", runs[0].text)
        assertEquals("abc", runs[1].text)
        val emoji = InputSourceSegmenter.segment("한글😀abc")
        assertEquals(2, emoji.size)
        assertEquals("한글😀", emoji[0].text)
        assertEquals("abc", emoji[1].text)
    }

    @Test
    fun compatJamoIsHangulAndWhitespaceOnlyIsNeutralRun() {
        val jamo = InputSourceSegmenter.segment("ㅋㅋ")
        assertEquals(1, jamo.size)
        assertEquals(InputSourceKind.HANGUL, jamo[0].kind)
        // 중립 문자만 있으면 kind=null 구간 하나 — 전환하지도, 상태를 바꾸지도 않는다.
        val neutral = InputSourceSegmenter.segment("   \n")
        assertEquals(1, neutral.size)
        assertNull(neutral[0].kind)
        assertTrue(InputSourceSegmenter.segment("").isEmpty())
    }

    // ── 전환 계획 ────────────────────────────────────────────────

    @Test
    fun hangulOnlyWithHangulStateNeedsNoSwitch() {
        val plan = InputSourceSegmenter.plan("안녕", currentSource = InputSourceKind.HANGUL, autoSwitch = true)
        assertEquals(0, plan.switchCount)
        assertFalse(plan.steps[0].switchBefore)
        assertEquals(InputSourceKind.HANGUL, plan.resultingSource)
    }

    @Test
    fun hangulOnlyWithAsciiStateSwitchesOnceFirst() {
        val plan = InputSourceSegmenter.plan("안녕", currentSource = InputSourceKind.ASCII, autoSwitch = true)
        assertEquals(1, plan.switchCount)
        assertTrue(plan.steps[0].switchBefore)
        assertEquals(InputSourceKind.HANGUL, plan.resultingSource)
    }

    @Test
    fun asciiOnlyWithAsciiStateNeedsNoSwitch() {
        val plan = InputSourceSegmenter.plan("hello 123", currentSource = InputSourceKind.ASCII, autoSwitch = true)
        assertEquals(0, plan.switchCount)
        assertFalse(plan.steps[0].switchBefore)
        assertEquals(InputSourceKind.ASCII, plan.resultingSource)
    }

    @Test
    fun mixedSentenceSwitchesBetweenRuns() {
        // 현재 소스가 한글: [한글 ] (전환 없음) → [abc ] (전환 1) → [한글] (전환 1) = 2회
        val fromHangul = InputSourceSegmenter.plan("한글 abc 한글", InputSourceKind.HANGUL, autoSwitch = true)
        assertEquals(3, fromHangul.steps.size)
        assertEquals(listOf(false, true, true), fromHangul.steps.map { it.switchBefore })
        assertEquals(2, fromHangul.switchCount)
        assertEquals(InputSourceKind.HANGUL, fromHangul.resultingSource)

        // 현재 소스가 영문: 첫 구간부터 다르므로 3회
        val fromAscii = InputSourceSegmenter.plan("한글 abc 한글", InputSourceKind.ASCII, autoSwitch = true)
        assertEquals(listOf(true, true, true), fromAscii.steps.map { it.switchBefore })
        assertEquals(3, fromAscii.switchCount)
        assertEquals(InputSourceKind.HANGUL, fromAscii.resultingSource)
    }

    @Test
    fun stateTrackingAcrossMessagesCountsSwitchKeys() {
        // 메시지 1: "한글 abc" (추정 불가에서 시작) → 첫 구간 전환 없음, abc 앞 1회 → 결과 영문
        val first = InputSourceSegmenter.plan("한글 abc", null, autoSwitch = true)
        assertEquals(1, first.switchCount)
        assertEquals(listOf(false, true), first.steps.map { it.switchBefore })
        assertEquals(InputSourceKind.ASCII, first.resultingSource)

        // 메시지 2: "다음" — 저장된 영문 상태와 다르므로 첫 구간 앞 1회 → 결과 한글
        val second = InputSourceSegmenter.plan("다음", first.resultingSource, autoSwitch = true)
        assertEquals(1, second.switchCount)
        assertEquals(listOf(true), second.steps.map { it.switchBefore })
        assertEquals(InputSourceKind.HANGUL, second.resultingSource)

        // 메시지 3: "hello" — 저장된 한글 상태와 다르므로 1회 → 결과 영문
        val third = InputSourceSegmenter.plan("hello", second.resultingSource, autoSwitch = true)
        assertEquals(1, third.switchCount)
        assertEquals(InputSourceKind.ASCII, third.resultingSource)

        // 같은 종류가 이어지면 전환 0회
        val fourth = InputSourceSegmenter.plan("world", third.resultingSource, autoSwitch = true)
        assertEquals(0, fourth.switchCount)
        assertEquals(InputSourceKind.ASCII, fourth.resultingSource)
    }

    @Test
    fun firstMessageWithUnknownStateDoesNotSendBlindSwitch() {
        // 추정 불가(null)면 첫 구간 앞에서는 전환 키를 보내지 않는다.
        val hangul = InputSourceSegmenter.plan("안녕", null, autoSwitch = true)
        assertEquals(0, hangul.switchCount)
        assertFalse(hangul.steps[0].switchBefore)
        assertEquals(InputSourceKind.HANGUL, hangul.resultingSource)

        val ascii = InputSourceSegmenter.plan("hi", null, autoSwitch = true)
        assertEquals(0, ascii.switchCount)
        assertFalse(ascii.steps[0].switchBefore)
        assertEquals(InputSourceKind.ASCII, ascii.resultingSource)

        // 추정 불가여도 두 번째 구간부터는 종류가 바뀌므로 전환한다.
        val mixed = InputSourceSegmenter.plan("안녕 hi", null, autoSwitch = true)
        assertEquals(1, mixed.switchCount)
        assertEquals(listOf(false, true), mixed.steps.map { it.switchBefore })
        assertEquals(InputSourceKind.ASCII, mixed.resultingSource)
    }

    @Test
    fun autoSwitchOffHasNoSwitchKeysAndKeepsState() {
        val plan = InputSourceSegmenter.plan("한글 abc 한글", InputSourceKind.ASCII, autoSwitch = false)
        assertEquals(3, plan.steps.size)
        assertEquals(0, plan.switchCount)
        assertTrue(plan.steps.none { it.switchBefore })
        // 꺼져 있으면 상태를 바꾸지 않는다.
        assertNull(plan.resultingSource)

        // 단일 구간도 마찬가지
        val single = InputSourceSegmenter.plan("안녕", InputSourceKind.ASCII, autoSwitch = false)
        assertEquals(0, single.switchCount)
        assertNull(single.resultingSource)
    }

    @Test
    fun neutralOnlyTextNeverSwitchesAndKeepsState() {
        val withState = InputSourceSegmenter.plan(" \n ", InputSourceKind.HANGUL, autoSwitch = true)
        assertEquals(0, withState.switchCount)
        assertTrue(withState.steps.none { it.switchBefore })
        assertEquals(InputSourceKind.HANGUL, withState.resultingSource)

        val unknown = InputSourceSegmenter.plan("  ", null, autoSwitch = true)
        assertEquals(0, unknown.switchCount)
        assertNull(unknown.resultingSource)
    }

    @Test
    fun switchStrokeIsCtrlSpaceFromHidKeyMap() {
        // macOS "이전 입력 소스 선택" 기본 단축키 Ctrl+Space — HidKeyMap.parseShortcut("CTRL+SPACE") 와 같다.
        assertEquals(KeyStroke(HidModifier.CTRL, HidKeyMap.KEY_SPACE), InputSourceSegmenter.SWITCH_STROKE)
        assertEquals(HidKeyMap.parseShortcut("CTRL+SPACE"), InputSourceSegmenter.SWITCH_STROKE)
        assertEquals("CTRL+SPACE", InputSourceSegmenter.SWITCH_SHORTCUT)
        // 지연은 150~250ms 범위.
        assertTrue(InputSourceSegmenter.SWITCH_DELAY_MS in 150L..250L)
    }
}

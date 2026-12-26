package com.hoonyplus.macble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.0 `!unlock` 순수 로직 테스트:
 * - 미설정 무시
 * - 시퀀스 순서: Left Shift → 1500ms 대기 → ASCII 직접 매핑 타이핑 → Enter
 * - 일반 텍스트 경로의 Ctrl+Space 입력 소스 전환이 끼어들지 않음
 * - 로그에 원문 암호가 없고 글자 수만 남음
 */
class UnlockSequenceTest {

    @Test
    fun `미설정이면 아무 키도 보내지 않는다`() {
        assertTrue(UnlockCommand.resolve(null) is UnlockCommand.Resolution.NotConfigured)
        assertTrue(UnlockCommand.resolve("") is UnlockCommand.Resolution.NotConfigured)
        assertEquals("잠금해제 암호 미설정 (!unlock 무시)", UnlockCommand.NOT_CONFIGURED_LOG)
    }

    @Test
    fun `설정되면 Shift 다음 1500ms 대기 후 타이핑하고 Enter 로 끝난다`() {
        val password = "Ab3!xy"
        val resolution = UnlockCommand.resolve(password)
        assertTrue(resolution is UnlockCommand.Resolution.Send)
        val seq = (resolution as UnlockCommand.Resolution.Send).sequence

        // ① Left Shift 1회 탭(화면 보호기 깨우기) — 키 코드 0(문자 입력 없음)
        assertEquals(KeyStroke(HidModifier.SHIFT, 0), seq.wakeStroke)
        // ② 약 1500ms 대기
        assertEquals(1500L, seq.wakeToTypeDelayMs)
        assertEquals(UnlockCommand.WAKE_TO_TYPE_DELAY_MS, seq.wakeToTypeDelayMs)
        // ③ 저장된 암호를 ASCII 직접 매핑으로 그대로(글자당 키 1개, 순서 유지)
        assertEquals(HidKeyMap.asciiDirectStrokes(password).strokes, seq.passwordStrokes)
        assertEquals(password.length, seq.passwordStrokes.size)
        assertEquals(password.length, seq.length)
        assertEquals(KeyStroke(HidModifier.SHIFT, 0x04), seq.passwordStrokes[0]) // A
        assertEquals(KeyStroke(HidModifier.NONE, 0x05), seq.passwordStrokes[1])  // b
        // ④ Enter 1회
        assertEquals(KeyStroke(HidModifier.NONE, HidKeyMap.KEY_ENTER), seq.enterStroke)

        // 전체 순서: Shift → 타이핑 → Enter (마지막이 Enter, 첫 키가 Shift)
        val all = seq.allStrokes()
        assertEquals(password.length + 2, all.size)
        assertEquals(seq.wakeStroke, all.first())
        assertEquals(seq.enterStroke, all.last())
        assertEquals(seq.passwordStrokes, all.subList(1, all.size - 1))
    }

    @Test
    fun `입력 소스 자동 전환 Ctrl+Space 가 끼어들지 않는다`() {
        // 대소문자·기호가 섞여도 ASCII 직접 매핑이라 Ctrl+Space 스트로크가 없다
        val seq = (UnlockCommand.resolve("Pass!Word#27") as UnlockCommand.Resolution.Send).sequence
        val switchStroke = InputSourceSegmenter.SWITCH_STROKE
        assertFalse(seq.allStrokes().contains(switchStroke))
        // Ctrl·Alt·GUI 수정키는 어느 키에도 없다(Shift 는 대문자·기호용으로만)
        assertTrue(
            seq.allStrokes().all {
                (it.modifier and (HidModifier.CTRL or HidModifier.ALT or HidModifier.GUI)) == 0
            }
        )
        // 맨 앞 Shift 외에 키 코드 0 인 수정키 단독 스트로크는 없다
        assertTrue(seq.passwordStrokes.all { it.keyCode != 0 })
    }

    @Test
    fun `한글이 섞인 저장 암호는 보내지 않는다`() {
        val resolution = UnlockCommand.resolve("abc한글")
        assertTrue(resolution is UnlockCommand.Resolution.Invalid)
        assertEquals(5, (resolution as UnlockCommand.Resolution.Invalid).length)
        assertFalse(UnlockCommand.isValidPassword("abc한글"))
        assertFalse(UnlockCommand.isValidPassword(""))
        assertFalse(UnlockCommand.isValidPassword("a\nb"))
        assertTrue(UnlockCommand.isValidPassword("S3cret!Pass#2026"))
    }

    @Test
    fun `로그에는 원문 없이 글자 수만 남는다`() {
        val password = "S3cret!Pass"
        val completion = UnlockCommand.completionLog(password.length)
        assertEquals("잠금해제 명령 !unlock 실행 (암호 전송 완료, 11자)", completion)
        assertFalse(completion.contains(password))
        assertFalse(completion.contains("S3cret"))
        val failure = UnlockCommand.failureLog(password.length)
        assertEquals("잠금해제 명령 !unlock 전송 실패 (11자)", failure)
        assertFalse(failure.contains(password))
        assertFalse(UnlockCommand.NOT_CONFIGURED_LOG.contains("S3cret"))
        assertFalse(UnlockCommand.INVALID_LOG.contains("S3cret"))
        // 시퀀스 객체의 toString 에도 원문이 없다(키 입력 열만 담는다)
        val seq = (UnlockCommand.resolve(password) as UnlockCommand.Resolution.Send).sequence
        assertNotNull(seq)
        assertFalse(seq.toString().contains(password))
        assertNull(seq.passwordStrokes.firstOrNull { it.keyCode == 0 })
    }
}

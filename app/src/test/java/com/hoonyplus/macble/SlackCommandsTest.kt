package com.hoonyplus.macble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlackCommandsTest {

    @Test
    fun `단축키 명령을 파싱한다`() {
        assertEquals(SlackCommands.LOG, SlackCommands.parse("!log"))
        assertEquals(SlackCommands.CONT, SlackCommands.parse("!cont"))
        assertEquals(SlackCommands.WAKE, SlackCommands.parse("!wake"))
        // 앞뒤 공백·줄바꿈은 허용
        assertEquals(SlackCommands.LOG, SlackCommands.parse("  !log\n"))
        assertEquals(SlackCommands.CONT, SlackCommands.parse("!cont "))
        assertEquals(SlackCommands.WAKE, SlackCommands.parse("  !wake\n"))
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("!teams"))
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("  !teams\n"))
    }

    @Test
    fun `명령이 아닌 메시지는 null`() {
        assertNull(SlackCommands.parse("!log now"))
        assertNull(SlackCommands.parse("!LOG"))
        assertNull(SlackCommands.parse("hello"))
        assertNull(SlackCommands.parse(""))
        assertNull(SlackCommands.parse("!log!cont"))
        assertNull(SlackCommands.parse("!wake now"))
        assertNull(SlackCommands.parse("!wakewake"))
        assertNull(SlackCommands.parse("wake"))
    }

    @Test
    fun `wake 는 대소문자를 가리지 않는다`() {
        // v0.2.9: !wake 만 대소문자 무시(기존 !log·!cont 는 그대로 정확히 일치)
        assertEquals(SlackCommands.WAKE, SlackCommands.parse("!WAKE"))
        assertEquals(SlackCommands.WAKE, SlackCommands.parse("!Wake"))
        assertEquals(SlackCommands.WAKE, SlackCommands.parse(" !wAkE \n"))
    }

    @Test
    fun `unlock 명령은 앞뒤 공백과 대소문자를 가리지 않는다`() {
        // v0.3.0: !unlock 은 앞뒤 공백 허용·대소문자 무시
        assertEquals(SlackCommands.UNLOCK, SlackCommands.parse("!unlock"))
        assertEquals(SlackCommands.UNLOCK, SlackCommands.parse("!UNLOCK"))
        assertEquals(SlackCommands.UNLOCK, SlackCommands.parse("!Unlock"))
        assertEquals(SlackCommands.UNLOCK, SlackCommands.parse("  !uNlOcK \n"))
        // 단축키 spec 은 없다(전용 경로로만 처리) — 일반 단축키로 해석되지 않음
        assertEquals("", SlackCommands.UNLOCK.spec)
        assertNull(HidKeyMap.parseShortcut(SlackCommands.UNLOCK.spec))
        // 명령이 아닌 메시지는 null
        assertNull(SlackCommands.parse("!unlock now"))
        assertNull(SlackCommands.parse("!unlockme"))
        assertNull(SlackCommands.parse("unlock"))
        assertNull(SlackCommands.parse("!unlock!wake"))
        // 기존 !log·!cont 는 여전히 정확히 일치할 때만(대소문자 무시 아님)
        assertNull(SlackCommands.parse("!LOG"))
        assertNull(SlackCommands.parse("!CONT"))
    }

    @Test
    fun `teams 명령은 앞뒤 공백과 대소문자를 가리지 않는다`() {
        // v0.3.1: !teams → ⌃⌥T (Teams 웹훅 로그 전송). 앞뒤 공백 허용·대소문자 무시.
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("!teams"))
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("!TEAMS"))
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("!Teams"))
        assertEquals(SlackCommands.TEAMS, SlackCommands.parse("  !tEaMs \n"))
        // 명령이 아닌 메시지는 null
        assertNull(SlackCommands.parse("!teams now"))
        assertNull(SlackCommands.parse("!teamsme"))
        assertNull(SlackCommands.parse("teams"))
        assertNull(SlackCommands.parse("!teams!wake"))
        assertNull(SlackCommands.parse("!team"))
    }

    @Test
    fun `teams 단축키는 Ctrl+Option+T 이고 다른 명령과 겹치지 않는다`() {
        assertEquals("CTRL+ALT+T", SlackCommands.TEAMS.spec)
        // T = 0x17 (a=0x04 + 19)
        val stroke = HidKeyMap.parseShortcut(SlackCommands.TEAMS.spec)!!
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x17), stroke)
        // HID 리포트: CTRL(0x01) | ALT(0x04) = 0x05, 키 코드 0x17
        val report = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode)
        assertEquals(0x05, report[0].toInt() and 0xFF)
        assertEquals(0, report[1].toInt())
        assertEquals(0x17, report[2].toInt() and 0xFF)
        // 기존 명령(!log ⌃⌥E, !cont ⌃⌥Z)과 키가 다르다
        assertNotEquals(SlackCommands.LOG.spec, SlackCommands.TEAMS.spec)
        assertNotEquals(SlackCommands.CONT.spec, SlackCommands.TEAMS.spec)
        assertNotEquals(HidKeyMap.parseShortcut(SlackCommands.LOG.spec), stroke)
        assertNotEquals(HidKeyMap.parseShortcut(SlackCommands.CONT.spec), stroke)
    }

    @Test
    fun `명령 단축키는 mac 스크립트의 단축어와 같다`() {
        // mac/README.md: ⌃⌥E = Claude 로그 보내기(send-claude-log.sh), ⌃⌥Z = Claude 재개(continue-claude.sh)
        assertEquals("CTRL+ALT+E", SlackCommands.LOG.spec) // v0.2.9: v0.2.8 의 ⌃⇧E 에서 원복
        assertEquals("CTRL+ALT+T", SlackCommands.TEAMS.spec) // v0.3.1: Teams 웹훅 로그 전송
        assertEquals("CTRL+ALT+Z", SlackCommands.CONT.spec)
        assertEquals("SHIFT", SlackCommands.WAKE.spec)
        // E = 0x08, Z = 0x1D.
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x08), HidKeyMap.parseShortcut(SlackCommands.LOG.spec))
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x1D), HidKeyMap.parseShortcut(SlackCommands.CONT.spec))
        assertEquals(KeyStroke(HidModifier.SHIFT, 0), HidKeyMap.parseShortcut(SlackCommands.WAKE.spec))
    }

    @Test
    fun `log 단축키는 ⌃⌥E 로 원복됐다`() {
        val stroke = HidKeyMap.parseShortcut(SlackCommands.LOG.spec)!!
        // v0.2.8 의 ⌃⇧E 와 다른 조합
        assertNotEquals(KeyStroke(HidModifier.CTRL or HidModifier.SHIFT, 0x08), stroke)
        assertEquals(HidModifier.CTRL or HidModifier.ALT, stroke.modifier)
        assertEquals(0, stroke.modifier and HidModifier.SHIFT)
        assertEquals(0, stroke.modifier and HidModifier.GUI)
        assertEquals(0x08, stroke.keyCode)
    }

    @Test
    fun `log 단축키 HID 리포트에는 Ctrl+Option+E 비트가 실린다`() {
        val stroke = HidKeyMap.parseShortcut(SlackCommands.LOG.spec)!!
        val report = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode)
        assertEquals(0x05, report[0].toInt() and 0xFF) // CTRL(0x01) | ALT(0x04)
        assertEquals(0, report[1].toInt())
        assertEquals(0x08, report[2].toInt() and 0xFF) // E
        assertEquals(HidKeyMap.parseShortcut("CTRL+ALT+E"), stroke)
    }

    @Test
    fun `wake 는 Left Shift 단독 press 리포트만 만든다`() {
        val stroke = HidKeyMap.parseShortcut(SlackCommands.WAKE.spec)!!
        val report = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode)
        // Shift(0x02) 비트만, 키 코드 없음 → 문자·Enter 입력 없음
        assertArrayEquals(byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00), report)
        assertEquals(0, stroke.keyCode)
        assertEquals(HidModifier.SHIFT, stroke.modifier)
        assertEquals(0, stroke.modifier and (HidModifier.CTRL or HidModifier.ALT or HidModifier.GUI or HidModifier.RIGHT_SHIFT))
    }
}

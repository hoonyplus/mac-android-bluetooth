package com.hoonyplus.macble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlackCommandsTest {

    @Test
    fun `단축키 명령을 파싱한다`() {
        assertEquals(SlackCommands.LOG, SlackCommands.parse("!log"))
        assertEquals(SlackCommands.CONT, SlackCommands.parse("!cont"))
        // 앞뒤 공백·줄바꿈은 허용
        assertEquals(SlackCommands.LOG, SlackCommands.parse("  !log\n"))
        assertEquals(SlackCommands.CONT, SlackCommands.parse("!cont "))
    }

    @Test
    fun `명령이 아닌 메시지는 null`() {
        assertNull(SlackCommands.parse("!log now"))
        assertNull(SlackCommands.parse("!LOG"))
        assertNull(SlackCommands.parse("hello"))
        assertNull(SlackCommands.parse(""))
        assertNull(SlackCommands.parse("!log!cont"))
    }

    @Test
    fun `명령 단축키는 mac 스크립트의 단축어와 같다`() {
        // mac/README.md: ⌃⇧E = Claude 로그 보내기(send-claude-log.sh), ⌃⌥Z = Claude 재개(continue-claude.sh)
        assertEquals("CTRL+SHIFT+E", SlackCommands.LOG.spec)
        assertEquals("CTRL+ALT+Z", SlackCommands.CONT.spec)
        // v0.2.8: E = 0x08, Z = 0x1D.
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.SHIFT, 0x08), HidKeyMap.parseShortcut(SlackCommands.LOG.spec))
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x1D), HidKeyMap.parseShortcut(SlackCommands.CONT.spec))
    }

    @Test
    fun `log 단축키는 ALT 가 아니라 SHIFT 를 누른다`() {
        val stroke = HidKeyMap.parseShortcut(SlackCommands.LOG.spec)!!
        // v0.2.7 까지의 ⌃⌥E 와 다른 조합
        assertNotEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x08), stroke)
        assertEquals(HidModifier.CTRL, stroke.modifier and HidModifier.ALT.inv() and HidModifier.CTRL)
        assertEquals(0, stroke.modifier and HidModifier.ALT)
        assertEquals(0, stroke.modifier and HidModifier.GUI)
        assertEquals(HidModifier.CTRL or HidModifier.SHIFT, stroke.modifier)
    }

    @Test
    fun `log 단축키 HID 리포트에는 Ctrl+Shift+E 비트가 실린다`() {
        val stroke = HidKeyMap.parseShortcut(SlackCommands.LOG.spec)!!
        val report = HidKeyMap.reportFor(stroke.modifier, stroke.keyCode)
        assertEquals(0x03, report[0].toInt() and 0xFF) // CTRL(0x01) | SHIFT(0x02)
        assertEquals(0, report[1].toInt())
        assertEquals(0x08, report[2].toInt() and 0xFF) // E
        assertEquals(HidKeyMap.parseShortcut("CTRL+SHIFT+E"), stroke)
    }
}

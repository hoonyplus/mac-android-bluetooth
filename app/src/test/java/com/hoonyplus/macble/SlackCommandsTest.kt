package com.hoonyplus.macble

import org.junit.Assert.assertEquals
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
        // mac/README.md: ⌃⌥E = Claude 로그 보내기(send-claude-log.sh), ⌃⌥Z = Claude 재개(continue-claude.sh)
        assertEquals("CTRL+ALT+E", SlackCommands.LOG.spec)
        assertEquals("CTRL+ALT+Z", SlackCommands.CONT.spec)
        // macOS Option = HID ALT. E = 0x08, Z = 0x1D.
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x08), HidKeyMap.parseShortcut(SlackCommands.LOG.spec))
        assertEquals(KeyStroke(HidModifier.CTRL or HidModifier.ALT, 0x1D), HidKeyMap.parseShortcut(SlackCommands.CONT.spec))
    }
}

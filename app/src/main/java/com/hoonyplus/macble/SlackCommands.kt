package com.hoonyplus.macble

/**
 * Slack 채널에 보낸 단축키 명령 (v0.2.6).
 *
 * 슬랙 메시지가 아래 명령과 정확히 같으면 그 텍스트를 타이핑하지 않고
 * 단축키만 HID 로 보낸다. 단축키는 맥북의 Shortcuts 단축어(`mac/README.md`)와 같다.
 *
 * - `!log`  → `CTRL+SHIFT+E` (⌃⇧E): `mac/send-claude-log.sh` — 최근 Claude Code 로그를 슬랙으로 전송
 *   (v0.2.8: ⌃⌥E → ⌃⇧E. 맥북 Shortcuts 단축어의 키보드 단축키도 ⌃⇧E 로 맞춘다.)
 * - `!cont` → `CTRL+ALT+Z` (⌃⌥Z): `mac/continue-claude.sh` — Terminal 에서 `claude --continue` 재개
 */
data class SlackShortcutCommand(val command: String, val spec: String)

object SlackCommands {
    /** `!log` → ⌃⇧E (v0.2.8). `HidModifier.SHIFT` 는 macOS Shift 키다. */
    val LOG = SlackShortcutCommand("!log", "CTRL+SHIFT+E")

    /** `!cont` → ⌃⌥Z. */
    val CONT = SlackShortcutCommand("!cont", "CTRL+ALT+Z")

    val all: List<SlackShortcutCommand> = listOf(LOG, CONT)

    /** 메시지 전체가 명령이면(앞뒤 공백 무시) 그 명령을, 아니면 null. */
    fun parse(text: String): SlackShortcutCommand? {
        val trimmed = text.trim()
        return all.firstOrNull { it.command == trimmed }
    }
}

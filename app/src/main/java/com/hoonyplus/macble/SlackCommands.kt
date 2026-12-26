package com.hoonyplus.macble

/**
 * Slack 채널에 보낸 단축키 명령 (v0.2.6).
 *
 * 슬랙 메시지가 아래 명령과 정확히 같으면 그 텍스트를 타이핑하지 않고
 * 단축키만 HID 로 보낸다. 단축키는 맥북의 Shortcuts 단축어(`mac/README.md`)와 같다.
 *
 * - `!log`  → `CTRL+ALT+E` (⌃⌥E): `mac/send-claude-log.sh` — 최근 Claude Code 로그를 슬랙으로 전송
 *   (v0.2.9: v0.2.8 의 ⌃⇧E 에서 ⌃⌥E 로 원복. 맥북 Shortcuts 단축어 키 ⌃⌥E 와 맞춘다.)
 * - `!cont` → `CTRL+ALT+Z` (⌃⌥Z): `mac/continue-claude.sh` — Terminal 에서 `claude --continue` 재개
 * - `!wake` → `SHIFT` (Left Shift 단독 1회, v0.2.9): 문자·Enter 입력 없이
 *   macOS 화면 보호기 idle 타이머만 리셋한다 (앞뒤 공백 허용, 대소문자 무시).
 */
data class SlackShortcutCommand(val command: String, val spec: String)

object SlackCommands {
    /** `!log` → ⌃⌥E. `HidModifier.ALT` 는 macOS Option 키다. (v0.2.9 원복) */
    val LOG = SlackShortcutCommand("!log", "CTRL+ALT+E")

    /** `!cont` → ⌃⌥Z. */
    val CONT = SlackShortcutCommand("!cont", "CTRL+ALT+Z")

    /**
     * `!wake` → Left Shift 단독 press→release (v0.2.9).
     * `HidKeyMap.parseShortcut("SHIFT")` = `KeyStroke(HidModifier.SHIFT, 0)` — 수정키 비트만 있고
     * 키 코드가 0 이라 어떤 문자도 입력되지 않는다. 토큰 소모·터미널 출력·에코 없음.
     */
    val WAKE = SlackShortcutCommand("!wake", "SHIFT")

    val all: List<SlackShortcutCommand> = listOf(LOG, CONT, WAKE)

    /**
     * 메시지 전체가 명령이면(앞뒤 공백 무시) 그 명령을, 아니면 null.
     * `!wake` 만 대소문자 무시(v0.2.9), `!log`·`!cont` 는 기존처럼 정확히 일치.
     */
    fun parse(text: String): SlackShortcutCommand? {
        val trimmed = text.trim()
        return all.firstOrNull {
            it.command == trimmed || (it == WAKE && it.command.equals(trimmed, ignoreCase = true))
        }
    }
}

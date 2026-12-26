package com.hoonyplus.macble

/**
 * Slack 채널에 보낸 단축키 명령 (v0.2.6).
 *
 * 슬랙 메시지가 아래 명령과 정확히 같으면 그 텍스트를 타이핑하지 않고
 * 단축키만 HID 로 보낸다. 단축키는 맥북의 Shortcuts 단축어(`mac/README.md`)와 같다.
 *
 * - `!log`  → `CTRL+ALT+E` (⌃⌥E): `mac/send-claude-log.sh` — 최근 Claude Code 로그를 슬랙으로 전송
 *   (v0.2.9: v0.2.8 의 ⌃⇧E 에서 ⌃⌥E 로 원복. 맥북 Shortcuts 단축어 키 ⌃⌥E 와 맞춘다.)
 * - `!teams` (v0.3.1) → `CTRL+ALT+T` (⌃⌥T): `mac/send-claude-log-teams.sh` — 최근 Claude Code 로그를 Teams 웹훅으로 전송
 *   (앞뒤 공백 허용, 대소문자 무시)
 * - `!cont` → `CTRL+ALT+Z` (⌃⌥Z): `mac/continue-claude.sh` — Terminal 에서 `claude --continue` 재개
 * - `!wake` → `SHIFT` (Left Shift 단독 1회, v0.2.9): 문자·Enter 입력 없이
 *   macOS 화면 보호기 idle 타이머만 리셋한다 (앞뒤 공백 허용, 대소문자 무시).
 * - `!unlock` (v0.3.0): 단축키가 아니라 **전용 경로** — 기기에 암호화 저장한 맥북 잠금해제 암호를
 *   Left Shift 탭 → 1500ms 대기 → ASCII 직접 매핑 입력 → Enter 순서로 보낸다(MacBleApp → sendUnlockSequence).
 *   앞뒤 공백 허용, 대소문자 무시. `spec` 은 빈 문자열이며 sendShortcut 에 넘기지 않는다.
 */
data class SlackShortcutCommand(val command: String, val spec: String)

object SlackCommands {
    /** `!log` → ⌃⌥E. `HidModifier.ALT` 는 macOS Option 키다. (v0.2.9 원복) */
    val LOG = SlackShortcutCommand("!log", "CTRL+ALT+E")

    /**
     * `!teams` → ⌃⌥T (v0.3.1). Teams 웹훅 로그 전송 스크립트(⌃⌥T)와 같은 단축키.
     * 앞뒤 공백 허용, 대소문자 무시.
     */
    val TEAMS = SlackShortcutCommand("!teams", "CTRL+ALT+T")

    /** `!cont` → ⌃⌥Z. */
    val CONT = SlackShortcutCommand("!cont", "CTRL+ALT+Z")

    /**
     * `!wake` → Left Shift 단독 press→release (v0.2.9).
     * `HidKeyMap.parseShortcut("SHIFT")` = `KeyStroke(HidModifier.SHIFT, 0)` — 수정키 비트만 있고
     * 키 코드가 0 이라 어떤 문자도 입력되지 않는다. 토큰 소모·터미널 출력·에코 없음.
     */
    val WAKE = SlackShortcutCommand("!wake", "SHIFT")

    /**
     * `!unlock` (v0.3.0) — 저장된 맥북 잠금해제 암호 전송. 단축키 spec 이 없어 빈 문자열이다.
     * MacBleApp 이 이 명령을 따로 가로채 [UnlockCommand] 로 시퀀스를 만든다.
     */
    val UNLOCK = SlackShortcutCommand("!unlock", "")

    val all: List<SlackShortcutCommand> = listOf(LOG, TEAMS, CONT, WAKE, UNLOCK)

    /** 대소문자를 가리지 않는 명령: v0.2.9 `!wake`, v0.3.0 `!unlock`, v0.3.1 `!teams`. `!log`·`!cont` 는 정확히 일치. */
    private val caseInsensitive: Set<SlackShortcutCommand> = setOf(TEAMS, WAKE, UNLOCK)

    /**
     * 메시지 전체가 명령이면(앞뒤 공백 무시) 그 명령을, 아니면 null.
     * `!teams`(v0.3.1)·`!wake`(v0.2.9)·`!unlock`(v0.3.0) 은 대소문자 무시, `!log`·`!cont` 는 기존처럼 정확히 일치.
     */
    fun parse(text: String): SlackShortcutCommand? {
        val trimmed = text.trim()
        return all.firstOrNull {
            it.command == trimmed || (it in caseInsensitive && it.command.equals(trimmed, ignoreCase = true))
        }
    }
}

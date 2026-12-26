package com.hoonyplus.macble

/**
 * `!unlock` 한 번의 키 전송 시퀀스 (v0.3.0).
 *
 * 순서:
 * 1) [wakeStroke] — Left Shift 1회 탭(화면 보호기 깨우기)
 * 2) [wakeToTypeDelayMs] 대기 — 잠금 화면 암호 입력 칸 포커스 대기(약 1500ms)
 * 3) [passwordStrokes] — 저장된 암호를 US 배열 ASCII 직접 매핑 키로 순서대로 입력
 * 4) [enterStroke] — Enter 1회
 *
 * 텍스트 일반 경로(sendText)를 타지 않으므로 한/영 자동 전환(Ctrl+Space)이 끼어들지 않고,
 * 에코 가드에도 기록하지 않는다. 이 객체에는 키 입력 열만 담고 **원문 암호는 담지 않는다** —
 * 로그에는 글자 수([length])만 남긴다.
 */
data class UnlockSequence(
    val wakeStroke: KeyStroke = UnlockCommand.WAKE_STROKE,
    val wakeToTypeDelayMs: Long = UnlockCommand.WAKE_TO_TYPE_DELAY_MS,
    val passwordStrokes: List<KeyStroke>,
    val enterStroke: KeyStroke = UnlockCommand.ENTER_STROKE
) {
    /** 보낼 암호의 글자 수(= 키 입력 수). 원문 없이 개수만 로그에 쓰는 용도. */
    val length: Int get() = passwordStrokes.size

    /** 전체 키 입력 순서(Shift → 암호 키들 → Enter). 대기는 [wakeToTypeDelayMs] 로 별도 표시한다. */
    fun allStrokes(): List<KeyStroke> = listOf(wakeStroke) + passwordStrokes + enterStroke
}

/**
 * `!unlock` 의 순수 로직: 저장된 암호 문자열 → 보낼 시퀀스 결정.
 *
 * - 미설정(저장값 없음/빈 문자열): 아무 키도 보내지 않는다(`잠금해제 암호 미설정 (!unlock 무시)`).
 * - ASCII 직접 매핑이 불가능한 문자(한글 등)가 섞여 있으면: 아무 키도 보내지 않는다(잘못된 암호를 보내지 않기 위해).
 * - 정상: Shift → 1500ms → ASCII 직접 매핑 → Enter.
 */
object UnlockCommand {
    /** 저장된 암호가 없을 때 앱 로그에 남기는 한 줄. */
    const val NOT_CONFIGURED_LOG = "잠금해제 암호 미설정 (!unlock 무시)"

    /** 저장된 값에 키보드로 보낼 수 없는 문자가 있을 때 앱 로그에 남기는 한 줄(원문 없음). */
    const val INVALID_LOG = "잠금해제 명령 !unlock 무시 — 저장된 암호에 보낼 수 없는 문자 포함"

    /** 화면 보호기 깨우기(Left Shift) 뒤 잠금 화면 암호 칸이 포커스될 때까지 기다리는 시간(ms). */
    const val WAKE_TO_TYPE_DELAY_MS = 1500L

    /** Left Shift(0x02) 단독 1회 — 키 코드 0 이라 문자 입력 없음. */
    val WAKE_STROKE = KeyStroke(HidModifier.SHIFT, 0)

    /** Enter 1회. */
    val ENTER_STROKE = KeyStroke(HidModifier.NONE, HidKeyMap.KEY_ENTER)

    /** 완료 로그 한 줄 — 원문 없이 글자 수만. (brief 지정 문구) */
    fun completionLog(length: Int): String = "잠금해제 명령 !unlock 실행 (암호 전송 완료, ${length}자)"

    /** 전송 도중 실패 로그 한 줄 — 원문 없이 글자 수만. */
    fun failureLog(length: Int): String = "잠금해제 명령 !unlock 전송 실패 (${length}자)"

    /** 저장 가능한 암호인지 — 출력 가능한 ASCII 중 US 배열로 보낼 수 있는 문자만(영문·숫자·기호·공백). 한글 불가. */
    fun isValidPassword(password: String): Boolean =
        password.isNotEmpty() && password.all { HidKeyMap.supportsAsciiDirect(it) }

    sealed class Resolution {
        /** 저장된 암호가 없다 — 아무 키도 보내지 않는다. */
        object NotConfigured : Resolution()

        /** 저장된 값은 있지만 ASCII 직접 매핑으로 보낼 수 없다 — 아무 키도 보내지 않는다. */
        data class Invalid(val length: Int) : Resolution()

        /** 보낼 시퀀스가 준비됐다. */
        data class Send(val sequence: UnlockSequence) : Resolution()
    }

    /**
     * 저장된 암호(복호화된 값)로 `!unlock` 해석 결과를 만든다.
     * 미설정(null·빈 문자열)이면 [Resolution.NotConfigured].
     */
    fun resolve(storedPassword: String?): Resolution {
        if (storedPassword.isNullOrEmpty()) return Resolution.NotConfigured
        if (!isValidPassword(storedPassword)) return Resolution.Invalid(storedPassword.length)
        val typing = HidKeyMap.asciiDirectStrokes(storedPassword)
        return Resolution.Send(UnlockSequence(passwordStrokes = typing.strokes))
    }
}

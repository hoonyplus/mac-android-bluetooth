package com.hoonyplus.macble

/**
 * 에코 방지 (v0.2.6).
 *
 * 맥북에서 Slack 창이 앞에 떠 있으면(BLE 키보드가 Slack 입력 칸으로 글자를 보내면),
 * 그 글이 Slack 으로 다시 전송되어 같은 메시지가 이벤트로 돌아오고, 앱이 그걸 또 입력해
 * "보내고 → 되돌아오고"가 끝없이 반복된다.
 *
 * 방금 우리가 입력한 글과 내용이 같고, 입력한 지 [windowMs] 안에 도착한 메시지는
 * 되돌아온 에코로 보고 무시한다.
 */
class SlackEchoGuard(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private var lastText: String? = null
    private var lastAtMs: Long = 0L

    /** 방금 HID 로 입력을 끝낸 글을 기억한다. */
    fun record(text: String, nowMs: Long) {
        lastText = text
        lastAtMs = nowMs
    }

    /** 이 메시지가 방금 입력한 글의 에코인지. */
    fun isEcho(text: String, nowMs: Long): Boolean {
        val previous = lastText ?: return false
        val elapsed = nowMs - lastAtMs
        return previous == text && elapsed in 0..windowMs
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 6_000L
    }
}

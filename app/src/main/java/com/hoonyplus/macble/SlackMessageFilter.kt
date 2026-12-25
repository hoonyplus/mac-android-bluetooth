package com.hoonyplus.macble

/**
 * Slack Socket Mode `events_api` 의 message 이벤트 중 HID 로 입력할지 판정한다 (v0.2.6).
 *
 * v0.2.5 까지는 `bot_id` 가 있는 메시지(봇 메시지)를 모두 무시했는데,
 * 그러면 `claude-bt` 봇이 보낸 로그(`[claude log] …`)나 Slack CLI 로 보낸 테스트 메시지도
 * 맥북으로 입력되지 않는다. 이제 **우리 봇이 보낸 메시지**는 통과시키고, 다른 봇 메시지와
 * subtype 이벤트(편집·삭제·채널 입장 등)는 계속 무시한다.
 *
 * 우리 봇 판별에 쓰는 ID:
 * - 기본값(폴백): [OWN_BOT_ID] `B0CV8BEHW1H`, [OWN_USER_ID] `U0B5ULEL9N2` — `#claude-remote` 에
 *   실제로 나타나는 봇 메시지의 `bot_id`/`user` (Slack API `conversations.history` 로 확인).
 * - `SlackSocketManager` 가 Bot Token 으로 `auth.test` 를 호출해 얻은 `bot_id`/`user_id` 도
 *   허용 목록에 더한다(`claude-bt` 앱 기준 `B0D03PJKCHG` / `U0D07L34V6G`).
 *
 * 우리 봇 메시지를 HID 로 입력할 때 Slack 창이 앞에 있으면 그 글이 다시 Slack 메시지로
 * 돌아올 수 있는데, 그 자기 에코 루프는 [SlackEchoGuard] 가 막는다.
 */
object SlackMessageFilter {
    /** `#claude-remote` 에서 관찰된 우리 봇의 bot_id (auth.test 실패·토큰 없음 시 폴백). */
    const val OWN_BOT_ID = "B0CV8BEHW1H"

    /** 위 봇 메시지의 user 값 (auth.test 실패·토큰 없음 시 폴백). */
    const val OWN_USER_ID = "U0B5ULEL9N2"

    /**
     * @param subtype 메시지 subtype. 비어 있지 않으면 무시한다(편집·삭제·channel_join 등).
     * @param botId `bot_id` (없으면 빈 문자열)
     * @param userId `user` (없으면 빈 문자열)
     * @return true 면 HID 로 입력한다.
     */
    fun shouldAccept(
        subtype: String,
        botId: String,
        userId: String,
        ownBotIds: Set<String> = setOf(OWN_BOT_ID),
        ownUserIds: Set<String> = setOf(OWN_USER_ID)
    ): Boolean {
        if (subtype.isNotBlank()) return false
        // 사람이 보낸 메시지(bot_id 없음)는 그대로 통과.
        if (botId.isBlank()) return true
        // 봇 메시지는 우리 봇의 bot_id 이거나 user 가 우리 봇일 때만 통과.
        return botId in ownBotIds || (userId.isNotBlank() && userId in ownUserIds)
    }
}

package com.hoonyplus.macble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlackMessageFilterTest {

    @Test
    fun `사람이 보낸 메시지는 통과한다`() {
        // bot_id 없음 (사람이 보낸 메시지, 또는 우리가 입력한 글이 돌아온 에코 — 에코는 SlackEchoGuard 가 막는다)
        assertTrue(SlackMessageFilter.shouldAccept("", "", "U0B5ULEL9N2"))
        assertTrue(SlackMessageFilter.shouldAccept("", "", "UHUMAN0001"))
    }

    @Test
    fun `우리 봇이 보낸 메시지는 bot_id 로 통과한다`() {
        // #claude-remote 이력에서 본 우리 봇 메시지: bot_id=B0CV8BEHW1H, user=U0B5ULEL9N2, subtype 없음
        assertTrue(SlackMessageFilter.shouldAccept("", SlackMessageFilter.OWN_BOT_ID, SlackMessageFilter.OWN_USER_ID))
    }

    @Test
    fun `user 가 우리 봇이면 다른 bot_id 도 통과한다`() {
        assertTrue(SlackMessageFilter.shouldAccept("", "B0OTHERBOT", SlackMessageFilter.OWN_USER_ID))
    }

    @Test
    fun `auth test 로 확인한 봇 id 도 허용 목록에 더해 통과한다`() {
        // claude-bt 봇 토큰으로 auth.test → bot_id=B0D03PJKCHG, user_id=U0D07L34V6G
        val ownBots = setOf(SlackMessageFilter.OWN_BOT_ID, "B0D03PJKCHG")
        val ownUsers = setOf(SlackMessageFilter.OWN_USER_ID, "U0D07L34V6G")
        assertTrue(SlackMessageFilter.shouldAccept("", "B0D03PJKCHG", "U0D07L34V6G", ownBots, ownUsers))
        assertTrue(SlackMessageFilter.shouldAccept("", "B0CV8BEHW1H", "U0B5ULEL9N2", ownBots, ownUsers))
    }

    @Test
    fun `다른 봇 메시지는 계속 무시한다`() {
        assertFalse(SlackMessageFilter.shouldAccept("", "B0OTHERBOT", "U0OTHERUSER"))
    }

    @Test
    fun `subtype 이벤트는 우리 봇이어도 무시한다`() {
        assertFalse(SlackMessageFilter.shouldAccept("channel_join", "", "U0B5ULEL9N2"))
        assertFalse(SlackMessageFilter.shouldAccept("message_changed", SlackMessageFilter.OWN_BOT_ID, SlackMessageFilter.OWN_USER_ID))
        assertFalse(SlackMessageFilter.shouldAccept("bot_message", SlackMessageFilter.OWN_BOT_ID, SlackMessageFilter.OWN_USER_ID))
    }
}

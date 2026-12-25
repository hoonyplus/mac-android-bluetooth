package com.hoonyplus.macble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlackEchoGuardTest {
    @Test fun `방금 입력한 글과 같은 글이 창 안에 돌아오면 에코다`() {
        val g = SlackEchoGuard(windowMs = 6_000)
        g.record("hello 123", 1_000)
        assertTrue(g.isEcho("hello 123", 2_500))
    }

    @Test fun `창이 지나면 더 이상 에코가 아니다`() {
        val g = SlackEchoGuard(windowMs = 6_000)
        g.record("hello 123", 1_000)
        assertFalse(g.isEcho("hello 123", 7_001))
    }

    @Test fun `내용이 다르면 에코가 아니다`() {
        val g = SlackEchoGuard(windowMs = 6_000)
        g.record("hello 123", 1_000)
        assertFalse(g.isEcho("hello 456", 2_000))
    }

    @Test fun `아직 아무것도 입력하지 않았으면 에코가 아니다`() {
        val g = SlackEchoGuard()
        assertFalse(g.isEcho("hello 123", 1_000))
    }

    @Test fun `다시 입력하면 창이 새로 시작된다`() {
        val g = SlackEchoGuard(windowMs = 6_000)
        g.record("a", 0)
        g.record("a", 5_000)
        assertTrue(g.isEcho("a", 9_000))
    }
}

package me.rgunny.kachi.gateway.domain

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.fixture.UserLoginFixture
import me.rgunny.kachi.gateway.fixture.UserLoginFixture.NOW
import org.junit.jupiter.api.Test

class UserLoginTest {

    @Test
    fun `로그인한 지 30일이 된 때부터 끝난 로그인이다`() {
        val login = UserLoginFixture.login()
        val end = NOW + Duration.ofDays(30)

        assertFalse(login.isExpired(end.minusMillis(1)))
        assertTrue(login.isExpired(end))
    }

    @Test
    fun `토큰을 바꾼 로그인은 로그인한 시각을 이어받고 원본은 그대로다`() {
        val login = UserLoginFixture.login()
        val original = login.tokens
        val next = LoginTokens("access-2", NOW + Duration.ofMinutes(30), "refresh-2")

        val refreshed = login.refreshed(next)

        assertEquals(next, refreshed.tokens)
        assertEquals(NOW, refreshed.loggedInAt)
        assertEquals(original, login.tokens)
    }

    @Test
    fun `토큰은 toString에 드러나지 않는다`() {
        assertFalse(Regex("access-1|refresh-1").containsMatchIn(UserLoginFixture.login().toString()))
    }
}

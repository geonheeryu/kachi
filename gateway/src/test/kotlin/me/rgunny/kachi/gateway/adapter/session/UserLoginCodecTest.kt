package me.rgunny.kachi.gateway.adapter.session

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import me.rgunny.kachi.gateway.fixture.UserLoginFixture
import org.junit.jupiter.api.Test

class UserLoginCodecTest {

    @Test
    fun `적은 로그인을 그대로 읽는다`() {
        val login = UserLoginFixture.login()

        val decoded = UserLoginCodec.decode(UserLoginCodec.encode(login))

        assertEquals(login.tokens.accessToken, decoded.tokens.accessToken)
        assertEquals(login.tokens.accessTokenExpiresAt, decoded.tokens.accessTokenExpiresAt)
        assertEquals(login.tokens.refreshToken, decoded.tokens.refreshToken)
        assertEquals(login.loggedInAt, decoded.loggedInAt)
    }

    @Test
    fun `토큰은 toString에 드러나지 않는다`() {
        val login = UserLoginFixture.login()

        assertFalse(Regex("access-1|refresh-1").containsMatchIn("$login ${login.tokens}"))
    }
}

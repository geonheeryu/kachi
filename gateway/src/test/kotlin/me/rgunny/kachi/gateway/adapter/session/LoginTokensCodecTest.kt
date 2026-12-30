package me.rgunny.kachi.gateway.adapter.session

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import me.rgunny.kachi.gateway.fixture.LoginTokensFixture
import org.junit.jupiter.api.Test

class LoginTokensCodecTest {

    @Test
    fun `적은 토큰을 그대로 읽는다`() {
        val tokens = LoginTokensFixture.tokens()

        val decoded = LoginTokensCodec.decode(LoginTokensCodec.encode(tokens))

        assertEquals(tokens.accessToken, decoded.accessToken)
        assertEquals(tokens.accessTokenExpiresAt, decoded.accessTokenExpiresAt)
        assertEquals(tokens.refreshToken, decoded.refreshToken)
    }

    @Test
    fun `토큰은 toString에 드러나지 않는다`() {
        assertFalse(Regex("access-1|refresh-1").containsMatchIn(LoginTokensFixture.tokens().toString()))
    }
}

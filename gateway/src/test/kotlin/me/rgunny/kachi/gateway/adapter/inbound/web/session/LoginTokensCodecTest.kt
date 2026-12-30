package me.rgunny.kachi.gateway.adapter.inbound.web.session

import kotlin.test.assertEquals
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
}

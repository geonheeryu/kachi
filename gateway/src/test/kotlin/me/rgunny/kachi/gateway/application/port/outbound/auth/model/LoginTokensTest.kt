package me.rgunny.kachi.gateway.application.port.outbound.auth.model

import kotlin.test.assertFalse
import me.rgunny.kachi.gateway.fixture.LoginTokensFixture
import org.junit.jupiter.api.Test

class LoginTokensTest {

    @Test
    fun `토큰은 toString에 드러나지 않는다`() {
        assertFalse(Regex("access-1|refresh-1").containsMatchIn(LoginTokensFixture.tokens().toString()))
    }
}

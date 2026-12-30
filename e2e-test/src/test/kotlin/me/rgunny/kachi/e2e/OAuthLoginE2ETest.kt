package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.OAuthLoginBrowser
import me.rgunny.kachi.e2e.support.TestGoogleAccount
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

class OAuthLoginE2ETest : KachiCycleE2ETestBase() {

    @Test
    fun `처음 로그인한 Google 계정은 가입되고 다시 로그인하면 같은 사용자로 들어온다`() {
        val id = UUID.randomUUID().toString()
        val account = TestGoogleAccount(id = id, email = "login-$id@kachi.e2e", name = "로그인 사용자")
        cluster.googleOAuth.addAccount(account)
        val browser = OAuthLoginBrowser(cluster.userService.baseUrl, http, cluster.serviceTokens.gateway)

        val first = users.me(browser.loginWithGoogle(account))
        val second = users.me(browser.loginWithGoogle(account))

        assertEquals(account.email, first.path("email").asText())
        assertEquals(account.name, first.path("nickname").asText())
        assertEquals(first.path("id").asText(), second.path("id").asText())
    }
}

package me.rgunny.kachi.e2e

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.e2e.support.TestGoogleAccount
import me.rgunny.kachi.e2e.support.TestKeyword
import me.rgunny.kachi.e2e.support.UserServiceClient
import me.rgunny.kachi.e2e.support.WebBrowser
import org.junit.jupiter.api.Test

class OAuthLoginE2ETest : KachiCycleE2ETestBase() {

    @Test
    fun `처음 로그인한 Google 계정은 가입되고 다른 브라우저로 로그인하면 같은 사용자로 들어온다`() {
        val account = newAccount()

        val first = login(account).get(ME).expect(200).data
        val second = login(account).get(ME).expect(200).data

        assertEquals(account.email, first.path("email").asString())
        assertEquals(account.name, first.path("nickname").asString())
        assertEquals(first.path("id").asString(), second.path("id").asString())
    }

    @Test
    fun `로그인한 브라우저에서 채널을 연결하고 키워드를 등록한다`() {
        val browser = login(newAccount())
        val keyword = TestKeyword.unique("Web")

        browser.write("PUT", "/api/v1/me/channel-bindings/SLACK", mapOf("webhookUrl" to "${UserServiceClient.SLACK_WEBHOOK_PREFIX}web")).expect(200, 201)
        browser.write("POST", "/api/v1/me/keywords", mapOf("name" to keyword.displayName, "channels" to setOf(SLACK))).expect(201)

        val subscription = browser.get("/api/v1/me/keywords").expect(200).data.asIterable().single()
        assertEquals(listOf(SLACK), subscription.path("channels").asIterable().map { it.asString() })
    }

    @Test
    fun `access token이 끝나면 새로 받아 로그인을 이어 간다`() {
        val browser = login(newAccount())
        val issued = refreshTokenKeys(browser).single()

        cluster.infrastructure.expireAccessToken(browser.sessionId)
        val refreshed = refreshTokenKeys(browser).single()
        assertNotEquals(issued, refreshed)

        // 첫 재발급이 세션에 저장한 refresh token으로 다시 받음
        cluster.infrastructure.expireAccessToken(browser.sessionId)
        assertNotEquals(refreshed, refreshTokenKeys(browser).single())
    }

    @Test
    fun `로그아웃하면 그 브라우저의 로그인만 끝나고 refresh token이 폐기된다`() {
        val account = newAccount()
        val browser = login(account)
        val issued = refreshTokenKeys(browser)
        val other = login(account)

        val sessionId = browser.sessionId
        assertTrue(cluster.infrastructure.hasLoginSession(sessionId))

        browser.write("POST", "/logout").expect(204)

        assertFalse(cluster.infrastructure.hasLoginSession(sessionId))
        browser.get(ME).expect(401)
        val left = refreshTokenKeys(other)
        assertEquals(1, left.size)
        assertEquals(emptySet(), left intersect issued)
    }

    private fun newAccount(): TestGoogleAccount {
        val id = UUID.randomUUID().toString()
        return TestGoogleAccount(id = id, email = "login-$id@kachi.e2e", name = "로그인 사용자").also { cluster.googleOAuth.addAccount(it) }
    }

    private fun login(account: TestGoogleAccount): WebBrowser {
        return WebBrowser(cluster.gateway.baseUrl, http).also { it.loginWithGoogle(account) }
    }

    private fun refreshTokenKeys(browser: WebBrowser): Set<String> {
        val userId = browser.get(ME).expect(200).data.path("id").asString()
        return cluster.infrastructure.redisKeys("refresh_token:$userId:*").toSet()
    }

    private companion object {
        const val ME = "/api/v1/me"
    }
}

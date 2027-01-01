package me.rgunny.kachi.e2e

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.e2e.support.JsonHttpResponse
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.RegisteredUser
import me.rgunny.kachi.e2e.support.TestGoogleAccount
import me.rgunny.kachi.e2e.support.UserServiceClient
import me.rgunny.kachi.e2e.support.WebBrowser
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ReceivedNotificationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("로그인한 사용자는 자기가 받은 알림만 최근 순으로 나눠 읽는다")
    fun listReceivedNotifications() {
        val user = users.registerUser("received")
        val otherUser = users.registerUser("received-other")
        users.bindSlack(user)
        val messages = listOf("첫 번째 요약", "두 번째 요약").onEach { send(user.userId, it) }

        val firstPage = list(user, "size=1").expect(200).data
        val nextCursor = firstPage.path("nextCursor").asString()
        val lastPage = list(user, "size=1&cursor=$nextCursor").expect(200).data

        assertEquals(messages.last(), firstPage.path("notifications").single().path("message").asString())
        assertEquals(messages.first(), lastPage.path("notifications").single().path("message").asString())
        assertTrue(lastPage.path("nextCursor").isNull)
        assertTrue(list(otherUser, "size=1").expect(200).data.path("notifications").isEmpty)
    }

    @Test
    @DisplayName("로그인한 브라우저가 gateway로 받은 알림을 읽는다")
    fun listThroughGateway() {
        val id = UUID.randomUUID().toString()
        val account = TestGoogleAccount(id = id, email = "received-$id@kachi.e2e", name = "받는 사용자")
        cluster.googleOAuth.addAccount(account)
        val browser = WebBrowser(cluster.gateway.baseUrl, http).also { it.loginWithGoogle(account) }
        val webhook = mapOf("webhookUrl" to "${UserServiceClient.SLACK_WEBHOOK_PREFIX}received")
        browser.write("PUT", "/api/v1/me/channel-bindings/SLACK", webhook).expect(200, 201)
        send(browser.get("/api/v1/me").expect(200).data.path("id").asString(), "브라우저가 읽을 요약")

        val received = browser.get("/api/v1/me/notifications?size=20").expect(200).data

        assertEquals("브라우저가 읽을 요약", received.path("notifications").single().path("message").asString())
    }

    @Test
    @DisplayName("access token이 없으면 받은 알림을 읽을 수 없다")
    fun rejectMissingToken() {
        val response = http.get(receivedUrl("size=1")).expect(401)

        assertEquals("ACCESS_TOKEN_REQUIRED", response.json.path("error").path("code").asString())
    }

    private fun send(recipientId: String, message: String) {
        val requestId = "e2e-received-${UUID.randomUUID()}"
        http.post(
            "${cluster.notificationService.baseUrl}/api/v1/notifications",
            mapOf(
                "requestId" to requestId,
                "requester" to "e2e",
                "channel" to SLACK,
                "recipientId" to recipientId,
                "message" to message
            ),
            serviceToken = cluster.serviceTokens.notificationRequest
        ).expect(202)
        notifications.awaitStatus(requestId, NotificationStore.STATUS_SENT)
    }

    private fun list(user: RegisteredUser, query: String): JsonHttpResponse {
        return http.get(receivedUrl(query), user.accessToken)
    }

    private fun receivedUrl(query: String): String {
        return "${cluster.notificationService.baseUrl}/api/v1/me/notifications?$query"
    }
}

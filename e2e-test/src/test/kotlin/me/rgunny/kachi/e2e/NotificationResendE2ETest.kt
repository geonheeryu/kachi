package me.rgunny.kachi.e2e

import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlin.test.assertEquals
import me.rgunny.kachi.e2e.support.JsonHttpResponse
import me.rgunny.kachi.e2e.support.NotificationStore
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode

class NotificationResendE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("도착한 알림을 다시 보내면 새 알림이 발송되고 조작 기록이 남으며 같은 화면에서 다시 누른 요청은 거부된다")
    fun resendSentNotification() {
        val user = users.registerUser("resend")
        users.bindSlack(user)
        val requestId = "e2e-resend-${UUID.randomUUID()}"
        http.post(
            "${cluster.notificationService.baseUrl}/api/v1/notifications",
            mapOf(
                "requestId" to requestId,
                "requester" to "e2e",
                "channel" to SLACK,
                "recipientId" to user.userId,
                "message" to "재발송 확인",
            ),
            serviceToken = cluster.serviceTokens.notificationRequest
        ).expect(202)
        notifications.awaitStatus(requestId, NotificationStore.STATUS_SENT)
        val originalId = notifications.findByRecipient(user.userId, requestId).single().getString("_id")

        val resent = resend(originalId, seenResendCount = 0).expect(202)
        val repeated = resend(originalId, seenResendCount = 0).expect(409)

        val resentRequestId = "resend:$originalId:1"
        notifications.awaitStatus(resentRequestId, NotificationStore.STATUS_SENT)
        val created = notifications.findByRecipient(user.userId, resentRequestId).single()
        assertEquals(resent.data.path("notificationId").asString(), created.getString("_id"))
        assertEquals("재발송 확인", created.getString("message"))
        assertEquals(1, repeated.json.path("error").path("details").path("currentResendCount").asInt())
        assertEquals(1L, notifications.countByRequestIdPrefix("resend:$originalId:"))
        assertEquals(NotificationStore.STATUS_SENT, notifications.statusOf(requestId))
        val operation = operationsOf(resent.data.path("requestedAt").asString())
            .single { it.path("targetId").asString() == originalId }
        assertEquals("RESEND", operation.path("type").asString())
        assertEquals(created.getString("_id"), operation.path("createdNotificationId").asString())
        assertEquals("customer request", operation.path("reason").asString())
        assertEquals(subjectOf(users.loginAdmin(cluster.adminPassword)), operation.path("adminId").asString())
    }

    /** [resentAt]에 한 재발송의 기록을 운영 API로 읽는 함수. */
    private fun operationsOf(resentAt: String): List<JsonNode> {
        val at = Instant.parse(resentAt)
        return http.get(
            "${cluster.notificationService.baseUrl}/api/v1/admin/notification-operations" +
                "?type=RESEND&from=${at.minusSeconds(1)}&until=${at.plusSeconds(1)}",
            bearer = users.loginAdmin(cluster.adminPassword)
        ).expect(200).data.path("operations").toList()
    }

    private fun subjectOf(accessToken: String): String {
        val claims = String(Base64.getUrlDecoder().decode(accessToken.split('.')[1]))
        return http.jsonMapper.readTree(claims).path("sub").asString()
    }

    private fun resend(notificationId: String, seenResendCount: Int): JsonHttpResponse {
        return http.post(
            "${cluster.notificationService.baseUrl}/api/v1/admin/notifications/$notificationId/resend",
            mapOf("seenResendCount" to seenResendCount, "reason" to "customer request"),
            bearer = users.loginAdmin(cluster.adminPassword)
        )
    }
}

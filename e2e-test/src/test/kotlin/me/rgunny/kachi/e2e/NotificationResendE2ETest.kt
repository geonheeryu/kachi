package me.rgunny.kachi.e2e

import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.e2e.support.JsonHttpResponse
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.RegisteredUser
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
        val originalId = sendNotification(user, requestId)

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

    @Test
    @DisplayName("고른 여러 건을 다시 보내 새 알림과 조작 기록을 남긴다")
    fun resendSelectedNotifications() {
        val user = users.registerUser("bulk-resend")
        users.bindSlack(user)
        val originalIds = List(2) { sendNotification(user, "e2e-bulk-resend-${UUID.randomUUID()}") }
        val missingId = UUID.randomUUID().toString()

        val results = resendAll(originalIds + missingId).results()
        val repeated = resendAll(originalIds).results()

        assertEquals(originalIds + missingId, results.map { it.path("originalId").asString() })
        assertEquals(listOf("ACCEPTED", "ACCEPTED", "NOT_FOUND"), results.map { it.path("outcome").asString() })
        assertEquals(listOf("COUNT_MISMATCH", "COUNT_MISMATCH"), repeated.map { it.path("outcome").asString() })
        originalIds.forEach { notifications.awaitStatus("resend:$it:1", NotificationStore.STATUS_SENT) }
        val resentAt = notifications.findByRecipient(user.userId, "resend:").map { it.getDate("requestedAt").toInstant() }
        val operations = operationsBetween(resentAt.min().minusSeconds(1), resentAt.max().plusSeconds(1))
            .filter { it.path("targetId").asString() in originalIds }
        assertEquals(
            results.take(2).associate { it.path("originalId").asString() to it.path("notificationId").asString() },
            operations.associate { it.path("targetId").asString() to it.path("createdNotificationId").asString() },
        )
        assertEquals(2, operations.size)
        assertEquals(listOf("customer request"), operations.map { it.path("reason").asString() }.distinct())
    }

    @Test
    @DisplayName("같은 수신자의 알림은 발행 시각을 띄워 접수한다")
    fun spacePublishTimesOfSameRecipient() {
        val user = users.registerUser("bulk-resend-interval")
        users.bindSlack(user)
        val originalIds = List(2) { sendNotification(user, "e2e-bulk-resend-interval-${UUID.randomUUID()}") }

        val (first, second) = resendAll(originalIds).results()
            .map { notifications.publishableAt(it.path("notificationId").asString()) }

        val gap = Duration.between(first, second)
        assertTrue(gap >= PUBLISH_INTERVAL, "발행 간격 $gap")
    }

    /** 새 알림을 접수해 도착할 때까지 기다리고 그 식별자를 돌려주는 함수. */
    private fun sendNotification(user: RegisteredUser, requestId: String): String {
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
        return notifications.findByRecipient(user.userId, requestId).single().getString("_id")
    }

    private fun operationsOf(resentAt: String): List<JsonNode> {
        val at = Instant.parse(resentAt)
        return operationsBetween(at.minusSeconds(1), at.plusSeconds(1))
    }

    private fun operationsBetween(from: Instant, until: Instant): List<JsonNode> {
        return http.get(
            "${cluster.notificationService.baseUrl}/api/v1/admin/notification-operations" +
                "?type=RESEND&from=$from&until=$until",
            bearer = users.loginAdmin(cluster.adminPassword)
        ).expect(200).data.path("operations").toList()
    }

    private fun subjectOf(accessToken: String): String {
        val claims = String(Base64.getUrlDecoder().decode(accessToken.split('.')[1]))
        return http.jsonMapper.readTree(claims).path("sub").asString()
    }

    private fun resendAll(notificationIds: List<String>): JsonHttpResponse {
        return http.post(
            "${cluster.notificationService.baseUrl}/api/v1/admin/notifications/resend",
            mapOf(
                "targets" to notificationIds.map { mapOf("notificationId" to it, "seenResendCount" to 0) },
                "reason" to "customer request",
            ),
            bearer = users.loginAdmin(cluster.adminPassword)
        ).expect(200)
    }

    private fun JsonHttpResponse.results(): List<JsonNode> = data.path("results").toList()

    private fun resend(notificationId: String, seenResendCount: Int): JsonHttpResponse {
        return http.post(
            "${cluster.notificationService.baseUrl}/api/v1/admin/notifications/$notificationId/resend",
            mapOf("seenResendCount" to seenResendCount, "reason" to "customer request"),
            bearer = users.loginAdmin(cluster.adminPassword)
        )
    }

    private companion object {
        val PUBLISH_INTERVAL: Duration = Duration.ofSeconds(2)
    }
}

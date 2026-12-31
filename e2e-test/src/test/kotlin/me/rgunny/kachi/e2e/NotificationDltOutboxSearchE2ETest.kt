package me.rgunny.kachi.e2e

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import me.rgunny.kachi.e2e.support.KafkaSupport
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode

class NotificationDltOutboxSearchE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("접수한 알림의 outbox를 상태와 기간으로 찾는다")
    fun searchOutboxes() {
        val user = users.registerUser("outbox-search")
        users.bindSlack(user)
        val notificationId = http.post(
            "${cluster.notificationService.baseUrl}/api/v1/notifications",
            mapOf(
                "requestId" to "e2e-outbox-search-${UUID.randomUUID()}",
                "requester" to "e2e",
                "channel" to SLACK,
                "recipientId" to user.userId,
                "message" to "outbox 검색 확인",
            ),
            serviceToken = cluster.serviceTokens.notificationRequest
        ).expect(202).data.path("notificationId").asString()
        val createdAt = notifications.awaitPublishedOutbox(notificationId)

        val found = search("notification-outboxes", "PUBLISHED", createdAt).path("outboxes")
            .single { it.path("notificationId").asString() == notificationId }
        val dead = search("notification-outboxes", "DEAD", createdAt).path("outboxes")
            .filter { it.path("notificationId").asString() == notificationId }

        assertEquals("PUBLISHED", found.path("status").asString())
        assertEquals(createdAt, Instant.parse(found.path("createdAt").asString()))
        assertEquals(emptyList(), dead)
    }

    @Test
    @DisplayName("읽을 수 없는 발송 메시지를 DLT 목록에서 찾는다")
    fun searchDltMessages() {
        val messageKey = "e2e-dlt-search-${UUID.randomUUID()}"
        kafka.send(KafkaSupport.TOPIC_NOTIFICATION_DISPATCH, key = messageKey, value = KafkaSupport.UNREADABLE)
        val deadLetteredAt = notifications.awaitDltMessage(messageKey)

        val found = search("notification-dlt-messages", "PENDING", deadLetteredAt).path("messages")
            .single { it.path("messageKey").asString() == messageKey }

        assertEquals("PENDING", found.path("status").asString())
        assertEquals(KafkaSupport.TOPIC_NOTIFICATION_DISPATCH, found.path("originalTopic").asString())
        assertEquals(deadLetteredAt, Instant.parse(found.path("deadLetteredAt").asString()))
    }

    /** [at]이 든 1초 동안의 행을 상태로 찾는 함수. */
    private fun search(path: String, status: String, at: Instant): JsonNode {
        return http.get(
            "${cluster.notificationService.baseUrl}/api/v1/admin/$path?from=$at&until=${at.plusSeconds(1)}&status=$status&size=100",
            bearer = users.loginAdmin(cluster.adminPassword)
        ).expect(200).data
    }
}

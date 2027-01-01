package me.rgunny.kachi.e2e

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import me.rgunny.kachi.e2e.support.NotificationStore
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NotificationSearchE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("접수한 알림을 조건과 요청 식별자로 찾는다")
    fun searchNotifications() {
        val user = users.registerUser("search")
        users.bindSlack(user)
        val requestIds = List(2) { "e2e-search-${UUID.randomUUID()}" }
        requestIds.forEach { requestId ->
            http.post(
                "${cluster.notificationService.baseUrl}/api/v1/notifications",
                mapOf(
                    "requestId" to requestId,
                    "requester" to "e2e",
                    "channel" to SLACK,
                    "recipientId" to user.userId,
                    "message" to "알림 검색 확인",
                ),
                serviceToken = cluster.serviceTokens.notificationRequest
            ).expect(202)
            notifications.awaitStatus(requestId, NotificationStore.STATUS_SENT)
        }

        val found = search("requestId=${requestIds.first()}").path("notifications").single()
        val requestedAt = Instant.parse(found.path("requestedAt").asString())
        val conditions = "from=${requestedAt.minusSeconds(1)}&until=${requestedAt.plusSeconds(3600)}" +
            "&status=SENT&channel=$SLACK&recipientId=${user.userId}&size=1"
        val first = search(conditions)
        val second = search("$conditions&cursor=${first.path("nextCursor").asString()}")

        assertEquals(NotificationStore.STATUS_SENT, found.path("status").asString())
        assertEquals(
            requestIds.reversed(),
            listOf(first, second).map { it.path("notifications").single().path("requestId").asString() },
        )
        assertEquals(true, second.path("nextCursor").isNull)
    }

    private fun search(query: String) = http.get(
        "${cluster.notificationService.baseUrl}/api/v1/admin/notifications?$query",
        bearer = users.loginAdmin(cluster.adminPassword)
    ).expect(200).data
}

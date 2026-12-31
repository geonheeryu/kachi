package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.ai.contract.AiStoryQuarantinedEvent
import me.rgunny.kachi.e2e.support.KafkaSupport
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * story 격리 이벤트가 관리자의 알림으로 가는 사이클을 서비스 일곱 개 위에서 돈다.
 *
 * routing은 user-service의 관리자 목록(`/internal/users?role=ADMIN`)으로 fan-out한다.
 * 관리자는 local seed가 만든 계정이고, cluster가 준 seed 주소 셋으로 채널 바인딩 셋을 갖는다.
 */
class StoryQuarantineNotificationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("story 격리 이벤트가 오면 관리자가 바인딩한 채널마다 격리 알림이 발송된다")
    fun deliverStoryQuarantineToAdmins() {
        val admins = users.admins()
        assertTrue(admins.isNotEmpty(), "관리자가 있어야 한다")
        val event = AiStoryQuarantinedEvent(
            quarantineId = UUID.randomUUID().toString(),
            storyId = UUID.randomUUID().toString(),
            reason = AiStoryQuarantineReason.REPEATED_INPUT_FAILURE,
            keywords = listOf("nvidia"),
            article = null,
            pendingArticleCount = 1,
            oldestPendingAt = null,
            excludedArticles = emptyList(),
            quarantinedAt = Instant.now()
        )

        kafka.send(KafkaSupport.TOPIC_STORY_QUARANTINED, event.storyId, http.jsonMapper.writeValueAsString(event))

        val eventKey = "${event.quarantineId}:${event.quarantinedAt.toEpochMilli()}"
        admins.forEach { (adminId, channels) ->
            val sent = notifications.awaitSentChannels(adminId, requestIdPrefix = "qrt:$eventKey:u:$adminId:c:", expectedCount = channels.size)
            assertEquals(channels.toSet(), sent, "admin $adminId")
        }
        // 관리자가 아닌 수신자의 격리 알림 0건(전체 격리 알림 수와 관리자별 채널 수 합의 일치)
        assertEquals(admins.values.sumOf { it.size }.toLong(), notifications.countByRequestIdPrefix("qrt:$eventKey:"))
    }
}

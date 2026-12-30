package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.ai.contract.AiStoryQuarantinedEvent
import me.rgunny.kachi.e2e.support.KachiCluster
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestKeyword
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * story 격리 알림이 관리자에게 가는 사이클의 e2e 테스트.
 *
 * LLM stub이 이 story의 요약 요청을 모두 400으로 거절한다.
 * ai-service는 기사를 하나씩 제외하다가 한 라운드의 제외 상한에 닿으면 story를 격리한다.
 * 관리자는 local seed가 만든 계정이고, cluster가 준 seed 주소 셋으로 채널 바인딩 셋을 갖는다.
 */
class StoryQuarantineNotificationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("LLM이 story의 기사를 하나도 받지 않아 격리되면 관리자가 바인딩한 채널마다 격리 알림이 발송되고 구독자에게는 가지 않는다")
    fun deliverStoryQuarantineToAdmins() {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Broken")
        val user = users.registerUser("broken")
        users.bindSlack(user)
        users.subscribe(user, keyword.displayName, setOf(SLACK))
        cluster.llm.rejectRequests(marker)
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)
        assertEquals(MIN_NEW_ARTICLES, collectNews())

        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        val record = awaitRecordOf(KafkaSupport.TOPIC_STORY_QUARANTINED, storyId)
        val event = http.jsonMapper.readValue(record.value(), AiStoryQuarantinedEvent::class.java)
        assertEquals(AiStoryQuarantineReason.REPEATED_INPUT_FAILURE, event.reason)
        assertEquals(KachiCluster.MAX_EXCLUSIONS_PER_ROUND, event.excludedArticles.size)
        assertEquals(MIN_NEW_ARTICLES - KachiCluster.MAX_EXCLUSIONS_PER_ROUND, event.pendingArticleCount)

        assertDeliveredToEveryAdmin("qrt:${event.quarantineId}")
        assertEquals(0, notifications.countByRequestIdPrefix("sum:$storyId:"))
    }
}

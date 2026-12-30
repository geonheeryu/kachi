package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestKeyword
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals

/**
 * 기사 제외 알림이 관리자에게 가는 사이클의 e2e 테스트.
 *
 * LLM stub은 기사 셋 가운데 하나가 든 요청만 400으로 거절한다.
 */
class StoryArticleExclusionNotificationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("LLM이 받지 않는 기사 하나만 빼고 나머지를 요약해 구독자에게 보내고, 뺀 기사는 관리자에게 한 번 알린다")
    fun excludeRejectedArticleAndSummarizeTheRest() {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Exclude")
        val user = users.registerUser("exclude")
        users.bindSlack(user)
        users.subscribe(user, keyword.displayName, setOf(SLACK))
        val rejected = publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)[1]
        cluster.llm.rejectArticle(rejected.title)
        assertEquals(MIN_NEW_ARTICLES, collectNews())

        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        val summary = awaitSummaryOf(storyId)
        assertEquals(MIN_NEW_ARTICLES - 1, summary.sourceNewsCount)
        notifications.awaitStatus(summaryRequestId(summary, user.userId, SLACK), NotificationStore.STATUS_SENT)

        val record = awaitRecordOf(KafkaSupport.TOPIC_STORY_ARTICLES_EXCLUDED, storyId)
        val event = http.jsonMapper.readValue(record.value(), AiStoryArticlesExcludedEvent::class.java)
        val article = event.articles.single()
        assertEquals(rejected.title, article.title)
        assertEquals(AiStoryArticleExclusionReason.INPUT_FAILURE, article.reason)
        val eventKey = "exc:$storyId:${event.cutSeq}"
        assertDeliveredToEveryAdmin(eventKey)

        // 같은 레코드를 다시 넣는다. routing의 RoutingJob이 두 번째 fan-out을 막는다.
        val deliveredCount = notifications.countByRequestIdPrefix("$eventKey:").toInt()
        kafka.send(KafkaSupport.TOPIC_STORY_ARTICLES_EXCLUDED, record.key(), record.value())
        val requested = kafka.recordsOf(KafkaSupport.TOPIC_NOTIFICATION_REQUESTED, expected = deliveredCount + 1, timeout = Duration.ofSeconds(10)) {
            it.key().startsWith("$eventKey:")
        }
        assertEquals(deliveredCount, requested.size)
    }
}

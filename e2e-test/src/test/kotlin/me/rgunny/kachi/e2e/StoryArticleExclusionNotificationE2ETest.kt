package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiExcludedStoryArticle
import me.rgunny.kachi.ai.contract.AiLlmAttempt
import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.e2e.support.KafkaSupport
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 기사 제외 이벤트가 관리자에게 알림으로 가는 경로를 확인한다.
 *
 * 이벤트는 계약 타입으로 만들어 `ai.story.articles-excluded`에 직접 넣는다.
 */
class StoryArticleExclusionNotificationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("기사 제외 이벤트를 두 번 받아도 관리자가 바인딩한 채널마다 알림이 한 번 발송된다")
    fun deliverArticleExclusionToAdmins() {
        val storyId = UUID.randomUUID().toString()
        val admins = users.admins()
        assertTrue(admins.isNotEmpty(), "관리자가 있어야 한다")
        val payload = http.jsonMapper.writeValueAsString(exclusionEvent(storyId))

        kafka.send(KafkaSupport.TOPIC_STORY_ARTICLES_EXCLUDED, storyId, payload)
        kafka.send(KafkaSupport.TOPIC_STORY_ARTICLES_EXCLUDED, storyId, payload)

        admins.forEach { (adminId, channels) ->
            val sent = notifications.awaitSentChannels(
                adminId,
                requestIdPrefix = "exc:$storyId:$CUT_SEQ:u:$adminId:c:",
                expectedCount = channels.size,
            )
            assertEquals(channels.toSet(), sent, "admin $adminId")
        }
        assertEquals(admins.values.sumOf { it.size }.toLong(), notifications.countByRequestIdPrefix("exc:$storyId:"))
    }

    private fun exclusionEvent(storyId: String): AiStoryArticlesExcludedEvent {
        return AiStoryArticlesExcludedEvent(
            storyId = storyId,
            cutSeq = CUT_SEQ,
            keywords = listOf("nvidia"),
            articles = listOf(
                AiExcludedStoryArticle(
                    newsId = "news-1",
                    title = "TSMC earnings",
                    source = "GOOGLE",
                    url = "https://news.example.com/1",
                    reason = AiStoryArticleExclusionReason.INPUT_FAILURE,
                    excludedAt = OCCURRED_AT,
                    attempts = listOf(AiLlmAttempt(model = "llama", failureCode = "LLM_REQUEST_REJECTED", httpStatus = 400)),
                )
            ),
            pendingArticleCount = 0,
            occurredAt = OCCURRED_AT,
        )
    }

    private companion object {
        const val CUT_SEQ = 7L
        val OCCURRED_AT: Instant = Instant.parse("2026-06-13T00:00:00Z")
    }
}

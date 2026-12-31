package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiDevelopmentKind
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestKeyword
import me.rgunny.kachi.e2e.support.RegisteredUser
import me.rgunny.kachi.story.contract.StorySplitEvent
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StorySplitRejectionReason
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * 요약 중 다른 사건으로 판정된 기사의 분리 요청과 그 응답의 e2e 테스트.
 *
 * LLM stub은 story의 둘째 묶음을 `NEW_STORY`로 판정한다.
 * story-service는 그 기사들의 임베딩을 남는 기사와 견줘 나누거나 거절한다.
 */
class StorySplitE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("다른 사건으로 판정된 기사들은 새 story로 나뉘어 따로 요약되고 구독자에게 알림이 따로 간다")
    fun summarizeSplitStorySeparately() {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Split")
        val user = subscriber(keyword)
        val storyId = summarizeFirstArticles(marker, keyword)

        cluster.llm.respondSummary(marker, title = "갈라진 사건 요약", content = "갈라진 사건 본문", developmentKind = "NEW_STORY")
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES, event = marker.branch)
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        assertEquals(storyId, awaitStoryOf(keyword, MIN_NEW_ARTICLES * 2))

        val split = http.jsonMapper.readValue(
            awaitRecordOf(KafkaSupport.TOPIC_STORY_SPLIT, storyId).value(),
            StorySplitEvent::class.java
        )
        assertEquals(MIN_NEW_ARTICLES, split.newsIds.size)
        val summary = awaitSummaryOf(split.newStoryId)
        assertEquals("갈라진 사건 요약", summary.title)
        assertEquals(AiDevelopmentKind.DEVELOPMENT, summary.developmentKind)
        assertEquals(MIN_NEW_ARTICLES, summary.sourceNewsCount)
        notifications.awaitStatus(summaryRequestId(summary, user.userId, SLACK), NotificationStore.STATUS_SENT)
        assertEquals(1, notifications.countByRequestIdPrefix("sum:$storyId:"))
    }

    @Test
    @DisplayName("story-service가 분리를 거절한 기사들은 같은 story의 다음 요약에 실려 알림으로 간다")
    fun summarizeRejectedSplitInSameStory() {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Similar")
        val user = subscriber(keyword)
        val storyId = summarizeFirstArticles(marker, keyword)

        cluster.llm.respondSummary(marker, title = "이어진 사건 요약", content = "이어진 사건 본문", developmentKind = "NEW_STORY")
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES, event = "${marker.value}-next")
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        assertEquals(storyId, awaitStoryOf(keyword, MIN_NEW_ARTICLES * 2))

        val rejection = http.jsonMapper.readValue(
            awaitRecordOf(KafkaSupport.TOPIC_STORY_SPLIT_REJECTED, storyId).value(),
            StorySplitRejectedEvent::class.java
        )
        assertEquals(StorySplitRejectionReason.TOO_SIMILAR, rejection.reason)
        assertEquals(MIN_NEW_ARTICLES, rejection.newsIds.size)
        val summary = awaitSummaryOf(storyId, version = 2)
        assertEquals("이어진 사건 요약", summary.title)
        assertEquals(AiDevelopmentKind.DEVELOPMENT, summary.developmentKind)
        assertEquals(MIN_NEW_ARTICLES * 2, summary.sourceNewsCount)
        notifications.awaitStatus(summaryRequestId(summary, user.userId, SLACK), NotificationStore.STATUS_SENT)
    }

    private fun subscriber(keyword: TestKeyword): RegisteredUser {
        val user = users.registerUser("split")
        users.bindSlack(user)
        users.subscribe(user, keyword.displayName, setOf(SLACK))
        return user
    }

    /** 기사 [MIN_NEW_ARTICLES]건으로 story의 첫 요약 버전을 만들고 그 storyId를 돌려주는 함수. */
    private fun summarizeFirstArticles(marker: StoryMarker, keyword: TestKeyword): String {
        cluster.llm.respondSummary(marker, title = "첫 요약", content = "첫 본문")
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        awaitSummaryOf(storyId)
        return storyId
    }
}

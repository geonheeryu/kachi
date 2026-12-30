package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ExcludedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.FailedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.LlmAttempt
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.StoryQuarantineReason
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@DisplayName("AiStoryQuarantinedEventMapper")
class AiStoryQuarantinedEventMapperTest {

    @Test
    @DisplayName("격리 계약의 값을 command로 옮긴다")
    fun toCommand() {
        val command = AiStoryQuarantinedEventMapper.toCommand(RoutingTestFixture.storyQuarantinedEvent())

        assertEquals(
            RouteQuarantineCommand(
                quarantineId = "quarantine-1",
                storyId = "story-1",
                reason = StoryQuarantineReason.REPEATED_INPUT_FAILURE,
                keywords = listOf("nvidia", "tsmc"),
                article = FailedArticle(
                    title = "NVIDIA plant delayed",
                    source = "NAVER",
                    url = "https://news.example.com/4",
                    attempts = listOf(LlmAttempt(model = "llama", failureCode = "LLM_REQUEST_REJECTED", httpStatus = 400)),
                ),
                pendingArticleCount = 5,
                oldestPendingAt = NOW.minusSeconds(3600),
                excludedArticles = listOf(
                    ExcludedArticle(
                        title = "TSMC earnings",
                        source = "GOOGLE",
                        url = "https://news.example.com/1",
                        reason = ArticleExclusionReason.INPUT_FAILURE,
                        attempts = listOf(LlmAttempt(model = "llama", failureCode = "LLM_INVALID_RESPONSE", httpStatus = 200)),
                    )
                ),
                quarantinedAt = NOW,
            ),
            command,
        )
    }

    @ParameterizedTest
    @EnumSource(AiStoryQuarantineReason::class)
    @DisplayName("격리 사유는 같은 이름의 routing 사유로 옮긴다")
    fun mapReason(reason: AiStoryQuarantineReason) {
        val command = AiStoryQuarantinedEventMapper.toCommand(RoutingTestFixture.storyQuarantinedEvent().copy(reason = reason))

        assertEquals(reason.name, command.reason.name)
    }

    @Test
    @DisplayName("격리를 일으킨 기사와 가장 오래된 미요약 시각은 없을 수 있다")
    fun mapNulls() {
        val command = AiStoryQuarantinedEventMapper.toCommand(
            RoutingTestFixture.storyQuarantinedEvent().copy(article = null, oldestPendingAt = null)
        )

        assertNull(command.article)
        assertNull(command.oldestPendingAt)
    }

    @Test
    @DisplayName("schemaVersion이 다르면 거부한다")
    fun rejectSchemaVersion() {
        assertFailsWith<IllegalArgumentException> {
            AiStoryQuarantinedEventMapper.toCommand(RoutingTestFixture.storyQuarantinedEvent(schemaVersion = 1))
        }
    }

    @Test
    @DisplayName("storyId가 비면 거부한다")
    fun rejectBlankStoryId() {
        assertFailsWith<IllegalArgumentException> {
            AiStoryQuarantinedEventMapper.toCommand(RoutingTestFixture.storyQuarantinedEvent(storyId = " "))
        }
    }
}

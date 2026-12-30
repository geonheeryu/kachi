package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.ArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.ExcludedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.LlmAttempt
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteExclusionCommand
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("AiStoryArticlesExcludedEventMapper")
class AiStoryArticlesExcludedEventMapperTest {

    @Test
    @DisplayName("기사 제외 계약의 값을 command로 옮긴다")
    fun toCommand() {
        val command = AiStoryArticlesExcludedEventMapper.toCommand(RoutingTestFixture.storyArticlesExcludedEvent())

        assertEquals(
            RouteExclusionCommand(
                storyId = "story-1",
                cutSeq = 7,
                keywords = listOf("nvidia", "tsmc"),
                articles = listOf(
                    ExcludedArticle(
                        title = "TSMC earnings",
                        source = "GOOGLE",
                        url = "https://news.example.com/1",
                        reason = ArticleExclusionReason.INPUT_FAILURE,
                        attempts = listOf(LlmAttempt(model = "llama", failureCode = "LLM_INVALID_RESPONSE", httpStatus = 200)),
                    )
                ),
                pendingArticleCount = 2,
            ),
            command,
        )
    }

    @ParameterizedTest
    @EnumSource(AiStoryArticleExclusionReason::class)
    @DisplayName("제외 사유는 같은 이름의 routing 사유로 옮긴다")
    fun mapReason(reason: AiStoryArticleExclusionReason) {
        val article = RoutingTestFixture.excludedArticle().copy(reason = reason)

        val command = AiStoryArticlesExcludedEventMapper.toCommand(
            RoutingTestFixture.storyArticlesExcludedEvent(articles = listOf(article))
        )

        assertEquals(reason.name, command.articles.single().reason.name)
    }

    @Test
    @DisplayName("schemaVersion이 다르거나 storyId가 비거나 기사가 없으면 거부한다")
    fun rejectInvalidEvent() {
        listOf(
            RoutingTestFixture.storyArticlesExcludedEvent(schemaVersion = 2),
            RoutingTestFixture.storyArticlesExcludedEvent(storyId = " "),
            RoutingTestFixture.storyArticlesExcludedEvent(articles = emptyList()),
        ).forEach { event ->
            assertFailsWith<IllegalArgumentException> { AiStoryArticlesExcludedEventMapper.toCommand(event) }
        }
    }
}

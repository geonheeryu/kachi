package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.keyword.ExpandedKeyword
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.fixture.AiTestFixture

/**
 * 키워드 확장과 story 요약을 지원하는 LLM provider fake.
 */
class FakeLlmProviderPort : LlmProviderPort {
    var expandCallCount: Int = 0
    var summarizeStoryCallCount: Int = 0
    var failedKeywords: Set<AiKeyword> = emptySet()
    var failureByKeyword: Map<AiKeyword, Throwable> = emptyMap()
    var storyFailure: Throwable? = null
    var beforeStoryReply: suspend (List<StorySummaryArticle>) -> Unit = {}
    var fittingArticles: Int = Int.MAX_VALUE
    var storyDevelopmentKind: StoryDevelopmentKind = StoryDevelopmentKind.DEVELOPMENT
    var storyContent: String = "story 요약 후속 본문"
    var lastStoryPreviousSummary: PreviousStorySummary? = null
    var lastStoryArticles: List<StorySummaryArticle> = emptyList()

    override fun fittingArticleCount(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): Int = minOf(articles.size, fittingArticles)

    override suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult {
        expandCallCount += 1
        failIfRequested(keyword)

        return LlmKeywordExpansionResult(
            expandedKeywords = listOf(
                ExpandedKeyword.of("AI 반도체"),
                ExpandedKeyword.of("GPU")
            ).take(maxExpansions),
            metadata = AiTestFixture.keywordExpansionMetadata()
        )
    }

    override suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        summarizeStoryCallCount += 1
        lastStoryPreviousSummary = previousSummary
        lastStoryArticles = articles
        storyFailure?.let { throw it }
        beforeStoryReply(articles)

        return LlmStorySummaryResult(
            title = "${keywords.first().value} story 요약",
            content = storyContent,
            sentiment = NewsSummarySentiment.NEUTRAL,
            developmentKind = storyDevelopmentKind,
            metadata = AiTestFixture.storySummaryMetadata()
        )
    }

    private fun failIfRequested(keyword: AiKeyword) {
        failureByKeyword[keyword]?.let { throw it }

        if (keyword in failedKeywords) {
            throw IllegalStateException("LLM failure")
        }
    }
}

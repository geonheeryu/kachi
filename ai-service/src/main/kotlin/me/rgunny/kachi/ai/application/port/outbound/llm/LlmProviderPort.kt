package me.rgunny.kachi.ai.application.port.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword

/**
 * LLM 호출을 추상화하는 출력 포트.
 *
 * 메서드는 용도 단위다.
 * API 규격과 전송 수단은 adapter 안에서 갈리고 이 계약에 드러나지 않는다.
 */
interface LlmProviderPort {

    /**
     * [articles]의 앞에서부터 한 번의 [summarizeStory]에 함께 넣을 수 있는 기사 수를 어림하는 함수.
     *
     * [articles]가 비어 있지 않으면 첫 기사 하나가 한도를 넘어도 1이다.
     */
    fun fittingArticleCount(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): Int

    suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult

    suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult
}

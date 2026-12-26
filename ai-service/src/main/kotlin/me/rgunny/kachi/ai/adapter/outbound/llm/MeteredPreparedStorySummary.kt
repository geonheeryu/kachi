package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryPlan
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreparedLlmStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword

/**
 * 위임 대상의 plan을 들고 호출은 [MeteredLlmModel]을 거치는 story 요약 실행 단위.
 */
class MeteredPreparedStorySummary(
    override val plan: LlmStorySummaryPlan,
    private val model: MeteredLlmModel
) : PreparedLlmStorySummary {

    override suspend fun summarize(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        return model.summarizeStory(keywords, previousSummary, articles)
    }
}

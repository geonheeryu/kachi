package me.rgunny.kachi.ai.domain.story

/**
 * 요약 라운드를 진행하는 기준.
 *
 * @property maxArticlesPerStep LLM 호출 한 번에 넣는 기사 수의 상한
 */
data class SummaryRoundPolicy(
    val maxArticlesPerStep: Int
) {
    init {
        require(maxArticlesPerStep >= 1) { "max-articles-per-llm-call은 1 이상이어야 합니다: $maxArticlesPerStep" }
    }
}

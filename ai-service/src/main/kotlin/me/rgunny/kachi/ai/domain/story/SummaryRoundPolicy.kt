package me.rgunny.kachi.ai.domain.story

/**
 * 요약 라운드를 진행하는 기준.
 *
 * @property maxArticlesPerStep LLM 호출 한 번에 넣는 기사 수의 상한
 * @property singleFailureThreshold 기사 한 건만 넣은 호출이 연속으로 입력 탓 실패를 하면 그 기사를 제외하는 횟수
 * @property maxExclusionsPerRound 한 라운드가 제외할 수 있는 기사 수
 * @property maxConsecutiveRestarts 기사 수가 어긋난 라운드가 연속으로 나오면 story를 격리하는 횟수
 */
data class SummaryRoundPolicy(
    val maxArticlesPerStep: Int,
    val singleFailureThreshold: Int,
    val maxExclusionsPerRound: Int,
    val maxConsecutiveRestarts: Int
) {
    init {
        require(maxArticlesPerStep >= 1) { "max-articles-per-llm-call은 1 이상이어야 합니다: $maxArticlesPerStep" }
        require(singleFailureThreshold >= 1) { "exclusion.single-failure-threshold는 1 이상이어야 합니다: $singleFailureThreshold" }
        require(maxExclusionsPerRound >= 0) { "exclusion.max-per-round는 0 이상이어야 합니다: $maxExclusionsPerRound" }
        require(maxConsecutiveRestarts >= 1) { "max-consecutive-restarts는 1 이상이어야 합니다: $maxConsecutiveRestarts" }
    }
}

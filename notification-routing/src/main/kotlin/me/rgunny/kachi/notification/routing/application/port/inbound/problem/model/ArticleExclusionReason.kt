package me.rgunny.kachi.notification.routing.application.port.inbound.problem.model

/**
 * 본문에 표시하는 기사 제외 사유.
 *
 * [label]은 본문에 적는 한국어 표기다.
 */
enum class ArticleExclusionReason(val label: String) {
    INPUT_FAILURE("모든 모델이 이 기사의 입력을 처리하지 못함"),
    INVALID_DRAFT("모델의 응답으로 요약을 만들지 못함"),
}

package me.rgunny.kachi.notification.routing.application.port.inbound.problem.model

/**
 * 격리 본문에 표시하는 격리 사유.
 *
 * [label]은 본문에 적는 한국어 표기다.
 */
enum class StoryQuarantineReason(val label: String) {
    REPEATED_INPUT_FAILURE("같은 입력의 요약 실패 반복"),
    ROUND_INCONSISTENT("요약한 기사 수와 저장된 기사 수의 반복된 어긋남"),
}

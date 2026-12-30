package me.rgunny.kachi.ai.application.port.inbound.story.model

/**
 * 분리 거절 반영의 결과.
 *
 * [returnedCount]는 요약 대상으로 되돌린 기사 수다. 그 요청의 응답을 기다리지 않는 기사는 세지 않는다.
 */
data class RejectStorySplitResult(
    val returnedCount: Int
)

package me.rgunny.kachi.notification.routing.application.port.inbound.problem.model

/**
 * 모델 후보 하나를 시도해 실패한 기록.
 */
data class LlmAttempt(
    val model: String,
    val failureCode: String,
    val httpStatus: Int?,
)

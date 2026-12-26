package me.rgunny.kachi.notification.domain.retry

enum class FailureCategory {
    TIMEOUT,
    RATE_LIMITED,
    TRANSIENT_ERROR,
    PERMANENT_ERROR,
    VALIDATION_ERROR,
    AUTHORIZATION_ERROR,
    CONFLICT,
    UNKNOWN,

    /** 채널에 나갔는지 알 수 없는 실패. */
    OUTCOME_UNKNOWN,
}

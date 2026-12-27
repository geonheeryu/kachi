package me.rgunny.kachi.notification.domain.retry

enum class RetryFailureCode(
    val code: String,
    val defaultMessage: String,
    val source: FailureSource,
    val category: FailureCategory,
) {
    VENDOR_TIMEOUT(
        code = "VENDOR_TIMEOUT",
        defaultMessage = "vendor timeout",
        source = FailureSource.VENDOR,
        category = FailureCategory.TIMEOUT,
    ),
    VENDOR_RATE_LIMITED(
        code = "VENDOR_RATE_LIMITED",
        defaultMessage = "vendor rate limited",
        source = FailureSource.VENDOR,
        category = FailureCategory.RATE_LIMITED,
    ),
    VENDOR_TRANSIENT_ERROR(
        code = "VENDOR_TRANSIENT_ERROR",
        defaultMessage = "vendor transient error",
        source = FailureSource.VENDOR,
        category = FailureCategory.TRANSIENT_ERROR,
    ),
    VENDOR_OUTCOME_UNKNOWN(
        code = "VENDOR_OUTCOME_UNKNOWN",
        defaultMessage = "vendor outcome unknown",
        source = FailureSource.VENDOR,
        category = FailureCategory.OUTCOME_UNKNOWN,
    ),
    INVALID_RECIPIENT(
        code = "INVALID_RECIPIENT",
        defaultMessage = "invalid recipient",
        source = FailureSource.VENDOR,
        category = FailureCategory.VALIDATION_ERROR,
    ),
    DISPATCH_NOT_READY(
        code = "DISPATCH_NOT_READY",
        defaultMessage = "dispatch not ready",
        source = FailureSource.APPLICATION,
        category = FailureCategory.TRANSIENT_ERROR,
    ),
    DISPATCH_PROCESSING_TIMEOUT(
        code = "DISPATCH_PROCESSING_TIMEOUT",
        defaultMessage = "dispatch processing timeout",
        source = FailureSource.APPLICATION,
        category = FailureCategory.TIMEOUT,
    ),
    RECIPIENT_RESOLVE_FAILED(
        code = "RECIPIENT_RESOLVE_FAILED",
        defaultMessage = "recipient resolve failed",
        source = FailureSource.APPLICATION,
        category = FailureCategory.TRANSIENT_ERROR,
    ),
    RECIPIENT_RESOLVE_TIMEOUT(
        code = "RECIPIENT_RESOLVE_TIMEOUT",
        defaultMessage = "recipient resolve timeout",
        source = FailureSource.APPLICATION,
        category = FailureCategory.TIMEOUT,
    ),
}

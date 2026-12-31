package me.rgunny.kachi.notification.service.support

import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW

/**
 * 상태와 기간으로 찾는 목록 API가 거부해야 하는 조건.
 */
enum class InvalidSearchCondition(vararg val parameters: Pair<String, String>) {
    MISSING_FROM(UNTIL),
    MISSING_UNTIL(FROM),
    EMPTY_PERIOD(FROM, "until" to FROM.second),
    REVERSED_PERIOD("from" to UNTIL.second, "until" to FROM.second),
    UNSTORABLE_FROM("from" to "-999999999-01-01T00:00:00Z", UNTIL),
    UNSTORABLE_UNTIL(FROM, "until" to "+999999999-01-01T00:00:00Z"),
    BLANK_STATUS(FROM, UNTIL, "status" to ""),
    BLANK_STATUS_ELEMENT(FROM, UNTIL, "status" to "PENDING,"),
    UNKNOWN_STATUS(FROM, UNTIL, "status" to "UNKNOWN"),
    BLANK_CURSOR(FROM, UNTIL, "cursor" to ""),
    INVALID_CURSOR(FROM, UNTIL, "cursor" to "unknown"),
    BLANK_SIZE(FROM, UNTIL, "size" to ""),
    REPEATED_SIZE(FROM, UNTIL, "size" to "10", "size" to "20"),
    SIZE_TOO_SMALL(FROM, UNTIL, "size" to "0"),
    SIZE_TOO_LARGE(FROM, UNTIL, "size" to "101"),
}

private val FROM = "from" to NOW.minusSeconds(3600).toString()
private val UNTIL = "until" to NOW.plusSeconds(3600).toString()

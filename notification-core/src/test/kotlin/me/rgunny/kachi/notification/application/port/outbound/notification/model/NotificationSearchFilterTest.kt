package me.rgunny.kachi.notification.application.port.outbound.notification.model

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("NotificationSearchFilter")
class NotificationSearchFilterTest {

    @ParameterizedTest
    @ValueSource(strings = ["", " "])
    @DisplayName("빈 사유로는 찾을 수 없다")
    fun rejectBlankReason(failureReason: String) {
        assertFailsWith<IllegalArgumentException> { filter(failureReason = failureReason) }
    }

    @Test
    @DisplayName("NUL이 든 사유로는 찾을 수 없다")
    fun rejectReasonWithNul() {
        assertFailsWith<IllegalArgumentException> { filter(failureReason = "rate\u0000limited") }
    }

    @ParameterizedTest
    @ValueSource(longs = [0, 1])
    @DisplayName("기간의 시작이 끝보다 늦거나 같으면 거부한다")
    fun rejectReversedPeriod(secondsBeforeFrom: Long) {
        assertFailsWith<IllegalArgumentException> { filter(until = NOW.minusSeconds(secondsBeforeFrom)) }
    }

    @Test
    @DisplayName("상태를 고르지 않으면 모든 상태에서 찾고, 사유로 찾을 때는 발송된 알림을 뺀다")
    fun searchedStatuses() {
        val all = NotificationStatus.entries.toSet()

        assertEquals(all, filter().searchedStatuses)
        assertEquals(all - NotificationStatus.SENT, filter(failureReason = "rate limited").searchedStatuses)
    }

    private fun filter(failureReason: String? = null, until: Instant = NOW.plusSeconds(1)): NotificationSearchFilter {
        return NotificationSearchFilter(
            statuses = emptySet(),
            channel = null,
            recipientId = null,
            failureReason = failureReason,
            excludeResent = false,
            from = NOW,
            until = until,
        )
    }
}

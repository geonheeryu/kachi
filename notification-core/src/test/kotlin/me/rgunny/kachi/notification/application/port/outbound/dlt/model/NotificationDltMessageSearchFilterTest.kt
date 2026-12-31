package me.rgunny.kachi.notification.application.port.outbound.dlt.model

import kotlin.test.assertFailsWith
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("NotificationDltMessageSearchFilter")
class NotificationDltMessageSearchFilterTest {

    @ParameterizedTest
    @ValueSource(longs = [0, 1])
    @DisplayName("DLT 목록의 기간은 시작이 끝보다 앞이 아니면 거부한다")
    fun rejectReversedPeriod(secondsBeforeFrom: Long) {
        assertFailsWith<IllegalArgumentException> {
            NotificationDltMessageSearchFilter(statuses = emptySet(), from = NOW, until = NOW.minusSeconds(secondsBeforeFrom))
        }
    }
}

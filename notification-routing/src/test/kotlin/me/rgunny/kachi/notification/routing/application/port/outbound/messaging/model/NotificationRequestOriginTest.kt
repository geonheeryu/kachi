package me.rgunny.kachi.notification.routing.application.port.outbound.messaging.model

import java.time.Instant
import kotlin.test.assertFailsWith
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationRequestOrigin")
class NotificationRequestOriginTest {

    @Test
    @DisplayName("요약 알림의 출처에 수집 시각이 없으면 거부한다")
    fun rejectSummaryWithoutCollectedAt() {
        assertFailsWith<IllegalArgumentException> { origin("summary-1", version = 2, earliestCollectedAt = null) }
    }

    @Test
    @DisplayName("요약에서 나오지 않은 출처에 수집 시각이 있으면 거부한다")
    fun rejectCollectedAtWithoutSummary() {
        assertFailsWith<IllegalArgumentException> { origin(null, version = null, RoutingTestFixture.NOW) }
    }

    @Test
    @DisplayName("요약 알림의 출처에 버전이 없으면 거부한다")
    fun rejectSummaryWithoutVersion() {
        assertFailsWith<IllegalArgumentException> { origin("summary-1", version = null, RoutingTestFixture.NOW) }
    }

    private fun origin(summaryId: String?, version: Long?, earliestCollectedAt: Instant?): NotificationRequestOrigin {
        return NotificationRequestOrigin(
            summaryId = summaryId,
            storyId = "story-1",
            version = version,
            keywords = emptyList(),
            userId = "user-1",
            earliestCollectedAt = earliestCollectedAt,
        )
    }
}

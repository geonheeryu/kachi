package me.rgunny.kachi.notification.application.port.inbound.admin.model

import kotlin.test.assertEquals
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationSummary")
class NotificationSummaryTest {

    @Test
    @DisplayName("다시 보낸 횟수를 싣는다")
    fun carryResendCount() {
        val notification = Notification.request(
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = ORIGIN,
            now = NOW,
        )

        val summary = NotificationSummary.from(notification.resend(NOW, "customer request").original)

        assertEquals(1, summary.resendCount)
    }
}

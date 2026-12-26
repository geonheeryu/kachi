package me.rgunny.kachi.notification.service.adapter.inbound.scheduler

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.notification.service.adapter.monitoring.NotificationBacklogMetrics
import me.rgunny.kachi.notification.service.adapter.monitoring.NotificationServiceMetricContract.Names
import me.rgunny.kachi.notification.service.fake.StubMeasureNotificationBacklogUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationBacklogScheduler")
class NotificationBacklogSchedulerTest {

    private val registry = SimpleMeterRegistry()
    private val useCase = StubMeasureNotificationBacklogUseCase()
    private val scheduler = NotificationBacklogScheduler(
        measureBacklogUseCase = useCase,
        metrics = NotificationBacklogMetrics(registry, MutableClock(NOW)),
    )

    @Test
    @DisplayName("측정값을 gauge recorder에 넘기고 실패하면 마지막 값을 지킨다")
    fun keepLastValueWhenMeasurementFails() {
        useCase.backlog = NotificationServiceTestFixture.notificationBacklog(deadCount = 2)
        scheduler.measure()
        useCase.failure = IllegalStateException("mongo down")

        scheduler.measure()

        assertEquals(2.0, registry.get(Names.DEAD_COUNT).gauge().value())
    }

    @Test
    @DisplayName("첫 측정이 실패하면 값을 내지 않는다")
    fun exposeNothingWhenFirstMeasurementFails() {
        useCase.failure = IllegalStateException("mongo down")

        scheduler.measure()

        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("취소는 잡지 않고 전파한다")
    fun propagateCancellation() {
        useCase.failure = CancellationException("cancelled")

        assertFailsWith<CancellationException> { scheduler.measure() }
    }
}

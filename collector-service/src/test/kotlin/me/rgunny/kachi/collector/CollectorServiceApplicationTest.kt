package me.rgunny.kachi.collector

import io.micrometer.core.instrument.MeterRegistry
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertNull

@ActiveProfiles("test")
@SpringBootTest
@Import(CollectorServiceTestContainersConfig::class)
class CollectorServiceApplicationTest {

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Test
    fun contextLoads() {
    }

    @Test
    @DisplayName("outbox 발행 대기 gauge는 첫 측정 전에 없다")
    fun exposeNoOutboxBacklogBeforeFirstMeasurement() {
        assertNull(meterRegistry.find(CollectorMetricContract.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP).gauge())
    }
}

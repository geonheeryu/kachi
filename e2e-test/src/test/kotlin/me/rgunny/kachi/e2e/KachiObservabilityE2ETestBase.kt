package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.KachiObservability
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

/** 저장소의 설정 파일로 띄운 Prometheus와 Grafana를 쓰는 e2e 시나리오 클래스의 뼈대. */
abstract class KachiObservabilityE2ETestBase : KachiCycleE2ETestBase() {
    protected lateinit var observability: KachiObservability

    @BeforeAll
    fun startObservability() {
        // Prometheus의 수집 대상이 아닌 gateway를 뺀 서비스
        val scraped = cluster.services() - cluster.gateway
        observability = KachiObservability(cluster.infrastructure.network, cluster.infrastructure.kafkaBootstrapInNetwork, scraped)
        observability.start()
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.alertRuleFileUids() - observability.alertRuleUids(http) })
    }

    @AfterAll
    fun stopObservability() {
        if (::observability.isInitialized) observability.close()
    }

    /** [remaining]이 비거나 [timeout]이 지날 때까지 다시 읽어 마지막 결과를 돌려주는 함수. */
    protected fun <T> awaitUntilNone(timeout: Duration, remaining: () -> Collection<T>): List<T> {
        val deadline = Instant.now().plus(timeout)
        while (true) {
            val left = remaining()
            if (left.isEmpty() || Instant.now().isAfter(deadline)) return left.toList()
            Thread.sleep(POLL_INTERVAL.toMillis())
        }
    }

    protected companion object {
        // 처음 뜬 서비스와 exporter의 지표가 모두 나오기를 기다리는 시간
        val METRICS_TIMEOUT: Duration = Duration.ofMinutes(3)
        val POLL_INTERVAL: Duration = Duration.ofSeconds(5)
    }
}

package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.AlertRuleCase
import me.rgunny.kachi.e2e.support.KachiObservability
import me.rgunny.kachi.e2e.support.constant
import me.rgunny.kachi.e2e.support.counter
import me.rgunny.kachi.e2e.support.gauge
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * 장애 알람 규칙이 울릴 때와 조용할 때를 가르는지 확인하는 테스트.
 */
class AlertRuleE2ETest : KachiCycleE2ETestBase() {
    private lateinit var observability: KachiObservability

    @BeforeAll
    fun startObservability() {
        observability = KachiObservability(cluster.infrastructure.network, cluster.services())
        observability.start()
    }

    @AfterAll
    fun stopObservability() {
        if (::observability.isInitialized) observability.close()
    }

    @Test
    @DisplayName("모든 규칙에 울리는 경우와 조용한 경우의 시험이 있다")
    fun coverEveryRule() {
        val (firing, quiet) = CASES.partition { it.firing.isNotEmpty() }

        assertEquals(observability.alertRuleUids(http), firing.map { it.ruleUid }.toSet())
        assertEquals(observability.alertRuleUids(http), quiet.map { it.ruleUid }.toSet())
    }

    @Test
    @DisplayName("규칙은 경우마다 정한 알람만 울린다")
    fun fireOnlyExpectedAlerts() {
        assertEquals("", observability.testAlertRules(http, CASES))
    }

    private companion object {
        val ONE_ALERT = listOf(emptyMap<String, String>())
        val QUIET = emptyList<Map<String, String>>()

        /** 시계열을 내는 서비스를 나타내는 label. */
        const val AI_SERVICE = "job=\"ai-service\",instance=\"ai-service\""
        const val WORKER = "job=\"notification-worker\",instance=\"notification-worker\""

        const val DISPATCH_DEAD = "kachi_notification_dispatch_total{result=\"dead\",channel=\"SLACK\",$WORKER}"
        const val RECOVERY_DEAD = "kachi_notification_processing_recovery_total{result=\"dead\",$WORKER}"
        const val DLT_PERSISTED = "kachi_notification_dlt_persist_total{result=\"persisted\",$WORKER}"
        const val WORKER_UPTIME = "process_uptime_seconds{$WORKER}"

        /** [minute]분에 한 번 오르는 counter. */
        fun onceAt(minute: Int) = counter { if (it == minute) 1 else 0 }

        /** 39분에 뜬 프로세스의 나이와, 첫 scrape 전에 이미 한 번 오른 counter. */
        fun raisedBeforeFirstScrape(series: String) = mapOf(
            series to gauge { if (it < 39) null else 1 },
            WORKER_UPTIME to gauge { if (it < 39) null else (it - 39) * 60 + 30 }
        )

        val CASES = listOf(
            AlertRuleCase(
                "kachi-service-down", "응답하지 않음",
                mapOf("up{$AI_SERVICE}" to gauge { if (it < 20) 1 else 0 }),
                23, listOf(mapOf("job" to "ai-service", "instance" to "ai-service"))
            ),
            AlertRuleCase("kachi-service-down", "1분 동안 응답하지 않음", mapOf("up{$AI_SERVICE}" to gauge { if (it == 20) 0 else 1 }), 21, QUIET),
            AlertRuleCase("kachi-service-down", "응답함", mapOf("up{$AI_SERVICE}" to constant(1)), 23, QUIET),

            AlertRuleCase("kachi-dispatch-dead", "하나가 DEAD로 끝남", mapOf(DISPATCH_DEAD to onceAt(38)), 41, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "첫 scrape 전에 DEAD로 끝남", raisedBeforeFirstScrape(DISPATCH_DEAD), 41, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "5분이 지남", mapOf(DISPATCH_DEAD to onceAt(20)), 41, QUIET),

            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝남", mapOf(RECOVERY_DEAD to onceAt(38)), 41, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "첫 scrape 전에 DEAD로 끝남", raisedBeforeFirstScrape(RECOVERY_DEAD), 41, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "5분이 지남", mapOf(RECOVERY_DEAD to onceAt(20)), 41, QUIET),

            AlertRuleCase("kachi-dispatch-dlt", "하나가 도착함", mapOf(DLT_PERSISTED to onceAt(38)), 41, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "첫 scrape 전에 도착함", raisedBeforeFirstScrape(DLT_PERSISTED), 41, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "5분이 지남", mapOf(DLT_PERSISTED to onceAt(20)), 41, QUIET)
        )
    }
}

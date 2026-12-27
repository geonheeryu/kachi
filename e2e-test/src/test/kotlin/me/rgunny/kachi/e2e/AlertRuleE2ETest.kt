package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.AlertRuleCase
import me.rgunny.kachi.e2e.support.counter
import me.rgunny.kachi.e2e.support.gauge
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AlertRuleE2ETest : KachiObservabilityE2ETestBase() {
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

        /** [minute]분에 한 번 올라 다음 분의 scrape부터 값이 보이는 counter. */
        fun onceAt(minute: Int) = counter { if (it == minute) 1 else 0 }

        /** 39분에 뜬 프로세스의 실행 시간과, 첫 scrape 전에 이미 한 번 오른 counter. */
        fun raisedBeforeFirstScrape(series: String) = mapOf(
            series to gauge { if (it < 39) null else 1 },
            WORKER_UPTIME to gauge { if (it < 39) null else (it - 39) * 60 + 30 }
        )

        val AI_SERVICE_DOWN = mapOf("up{$AI_SERVICE}" to gauge { if (it < 20) 1 else 0 })

        val CASES = listOf(
            AlertRuleCase("kachi-service-down", "2분째 응답하지 않음", AI_SERVICE_DOWN, 22, listOf(mapOf("job" to "ai-service", "instance" to "ai-service"))),
            AlertRuleCase("kachi-service-down", "응답하지 않은 지 1분", AI_SERVICE_DOWN, 21, QUIET),

            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 뒤 첫 scrape", mapOf(DISPATCH_DEAD to onceAt(20)), 21, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 지 5분 안", mapOf(DISPATCH_DEAD to onceAt(20)), 25, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 지 5분이 지남", mapOf(DISPATCH_DEAD to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-dispatch-dead", "기동 5분 안, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(DISPATCH_DEAD), 43, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "기동 5분 뒤, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(DISPATCH_DEAD), 44, QUIET),

            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 뒤 첫 scrape", mapOf(RECOVERY_DEAD to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 지 5분 안", mapOf(RECOVERY_DEAD to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 지 5분이 지남", mapOf(RECOVERY_DEAD to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-recovery-dead", "기동 5분 안, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(RECOVERY_DEAD), 43, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "기동 5분 뒤, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(RECOVERY_DEAD), 44, QUIET),

            AlertRuleCase("kachi-dispatch-dlt", "도착한 뒤 첫 scrape", mapOf(DLT_PERSISTED to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "도착한 지 5분 안", mapOf(DLT_PERSISTED to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "도착한 지 5분이 지남", mapOf(DLT_PERSISTED to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-dispatch-dlt", "기동 5분 안, 첫 scrape 전의 도착", raisedBeforeFirstScrape(DLT_PERSISTED), 43, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "기동 5분 뒤, 첫 scrape 전의 도착", raisedBeforeFirstScrape(DLT_PERSISTED), 44, QUIET)
        )
    }
}

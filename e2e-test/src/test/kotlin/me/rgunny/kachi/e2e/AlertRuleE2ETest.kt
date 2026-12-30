package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.AlertRuleCase
import me.rgunny.kachi.e2e.support.aging
import me.rgunny.kachi.e2e.support.constant
import me.rgunny.kachi.e2e.support.counter
import me.rgunny.kachi.e2e.support.gauge
import me.rgunny.kachi.e2e.support.gaugeAcrossOutage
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
        const val COLLECTOR_SERVICE = "job=\"collector-service\",instance=\"collector-service\""
        const val GATEWAY = "job=\"gateway\",instance=\"gateway\""
        const val ROUTING = "job=\"notification-routing\",instance=\"notification-routing\""
        const val WORKER = "job=\"notification-worker\",instance=\"notification-worker\""

        const val DISPATCH_DEAD = "kachi_notification_dispatch_total{result=\"dead\",channel=\"SLACK\",$WORKER}"
        const val DISPATCH_OUTCOME_UNKNOWN = "kachi_notification_dispatch_total{result=\"outcome_unknown\",channel=\"SLACK\",$WORKER}"
        const val RECOVERY_DEAD = "kachi_notification_processing_recovery_total{result=\"dead\",$WORKER}"
        const val DLT_PERSISTED = "kachi_notification_dlt_persist_total{result=\"persisted\",$WORKER}"
        const val ROUTING_DLT = "kachi_notification_routing_dlt_total{$ROUTING}"

        /** broker가 살아 있으면 늘 나오는 시계열. */
        const val SUMMARY_TOPIC = "kafka_topic_partition_current_offset{topic=\"ai.summary.created\",partition=\"0\"}"
        const val EXPORTER_UP = "up{job=\"kafka-exporter\",instance=\"kafka-exporter\"}"
        const val MYSQL_UP = "mysql_up{job=\"mysql-exporter\",instance=\"mysql-exporter\"}"
        const val REDIS_UP = "redis_up{job=\"redis-exporter\",instance=\"redis-exporter\"}"

        const val COLLECTION_RUN = "kachi_collector_run_total{result=\"succeeded\"}"
        const val COLLECTION_PARTIAL_RUN = "kachi_collector_run_total{result=\"partially_failed\"}"
        const val PENDING_AGE = "kachi_ai_story_pending_oldest_age_seconds"
        const val SUMMARY_DUE_LAG = "kachi_ai_story_summary_due_lag_seconds"
        const val SUMMARY_POSTPONED = "kachi_ai_story_summary_total{result=\"postponed\"}"
        const val SUMMARY_STEPS = "kachi_ai_story_summary_steps_total{kind=\"DEVELOPMENT\"}"
        const val SPLIT_PENDING_AGE = "kachi_ai_story_split_pending_oldest_age_seconds"
        const val UNREVIEWED_AGE = "kachi_ai_story_articles_excluded_unreviewed_oldest_age_seconds"
        const val QUARANTINE_AGE = "kachi_ai_story_quarantine_oldest_age_seconds"
        const val COLLECTOR_OUTBOX_AGE = "kachi_collector_outbox_pending_oldest_age_seconds{$COLLECTOR_SERVICE}"
        const val AI_OUTBOX_AGE = "kachi_ai_outbox_pending_oldest_age_seconds{$AI_SERVICE}"
        const val AI_OUTBOX_DEAD = "kachi_ai_outbox_dead_count{$AI_SERVICE}"
        const val AI_OUTBOX_MEASURED = "kachi_ai_outbox_backlog_last_success_timestamp_seconds{$AI_SERVICE}"
        const val AI_STORY_MEASURED = "kachi_ai_story_backlog_last_success_timestamp_seconds{$AI_SERVICE}"

        const val GROQ = "GROQ_QWEN3_27B"
        const val MISTRAL = "MISTRAL_SMALL_2603"

        const val AI_DLT_TOPIC = "ai.story.dlt"
        const val ASSEMBLY_DLT_TOPIC = "story.assembly.dlt"

        /** [minute]분에 한 번 올라 다음 분의 scrape부터 보이는 counter를 만드는 함수. */
        fun onceAt(minute: Int) = counter { if (it == minute) 1 else 0 }

        /** 39분에 뜬 프로세스의 실행 시간과 첫 scrape 전에 이미 한 번 오른 counter를 만드는 함수. */
        fun raisedBeforeFirstScrape(series: String, service: String = WORKER) = mapOf(
            series to gauge { if (it < 39) null else 1 },
            uptime(service) to gauge { if (it < 39) null else (it - 39) * 60 + 30 }
        )

        /** 수집 주기 10분마다 한 번 오르는 counter를 만드는 함수. */
        fun everyCollection() = counter { if (it % 10 == 9) 1 else 0 }

        /** 요약 재시도의 최대 간격 10분마다 한 번 오르는 counter를 만드는 함수. */
        fun everyRetry() = counter { if (it % 10 == 4) 1 else 0 }

        /** 39분에 처음 생긴 counter를 만드는 함수. */
        fun appearedWith(value: Int) = gauge { if (it < 39) null else value }

        fun browserRequest(status: Int) = "http_server_requests_seconds_count{$GATEWAY,uri=\"/api/v1/me\",status=\"$status\"}"

        /** 20분부터 1분에 하나씩 [failures]번 실패하고 [succeeded]번씩 성공하는 요청을 만드는 함수. */
        fun browserFailures(failures: Int, succeeded: Int) = mapOf(
            browserRequest(500) to counter { if (it in 20 until 20 + failures) 1 else 0 },
            browserRequest(200) to counter { succeeded }
        )

        /** 2시간 전에 뜬 gateway가 이미 다섯 번 실패했고 [read]인 분에만 지표를 읽은 상황을 만드는 함수. */
        fun oldBrowserFailures(read: (Int) -> Boolean) = mapOf(
            browserRequest(502) to gauge { if (read(it)) 5 else null },
            uptime(GATEWAY) to gauge { if (read(it)) 7200 + it * 60 else null }
        )

        /** 24분에 [before]번 실패한 gateway가 26분에 꺼지고 27분에 다시 떠 28분에 [after]번 실패한 상황을 만드는 함수. */
        fun browserFailuresAroundRestart(before: Int, after: Int) = mapOf(
            browserRequest(502) to gauge { if (it in 24..25) before else if (it >= 28 && after > 0) after else null },
            uptime(GATEWAY) to gauge { if (it < 26) 7200 + it * 60 else if (it == 26) null else (it - 27) * 60 + 30 }
        )

        /** gateway가 25분 45초에 다시 뜨고, 부팅 중의 수집이 한 번 실패한 뒤 앞과 같은 횟수([failures])만큼 실패한 상황을 만드는 함수. */
        fun browserFailuresAroundQuickRestart(failures: Int) = mapOf(
            browserRequest(502) to gauge { if (it < 24 || it == 26) null else failures },
            uptime(GATEWAY) to gauge { if (it < 26) 7200 + it * 60 else if (it == 26) null else (it - 27) * 60 + 75 }
        )

        /** 천 번 성공한 gateway가 Prometheus와 함께 20분에 멈췄다가 23분에 다시 떠 [failures]번 실패한 상황을 만드는 함수. */
        fun browserFailuresAfterOutage(failures: Int) = mapOf(
            browserRequest(200) to gaugeAcrossOutage { if (it <= 20) 1000 else if (it < 23) null else 1 },
            browserRequest(502) to gaugeAcrossOutage { if (it < 23) null else failures },
            uptime(GATEWAY) to gaugeAcrossOutage { if (it <= 20) 7200 + it * 60 else if (it < 23) null else (it - 23) * 60 + 30 }
        )

        fun uptime(service: String) = "process_uptime_seconds{$service}"

        fun providerFailure(provider: String) = "kachi_collector_provider_call_total{result=\"failed\",provider=\"$provider\"}"

        fun inferenceCall(target: String, result: String, code: String) =
            "kachi_story_inference_call_total{target=\"$target\",result=\"$result\",failure_code=\"$code\"}"

        fun summaryCall(result: String, code: String) =
            "kachi_ai_llm_call_total{use=\"STORY_SUMMARY\",result=\"$result\",failure_code=\"$code\"}"

        fun modelBlocked(model: String, reason: String) = "kachi_ai_llm_model_blocked{model=\"$model\",reason=\"$reason\"}"

        fun inputTruncated(model: String) = "kachi_ai_llm_input_truncated_total{model=\"$model\"}"

        fun usageUnknown(model: String) = "kachi_ai_llm_usage_unknown_total{model=\"$model\"}"

        fun storyRetryAge(topic: String) = "kachi_ai_story_consumer_retry_oldest_age_seconds{topic=\"$topic\",$AI_SERVICE}"

        fun requested(source: String, result: String) = "kachi_notification_request_total{source=\"$source\",result=\"$result\"}"

        fun routingRetryAge(kind: String) = "kachi_notification_routing_retry_oldest_age_seconds{kind=\"$kind\",$ROUTING}"

        fun inProgressAge(status: String) = "kachi_notification_in_progress_oldest_age_seconds{status=\"$status\"}"

        fun lag(partition: Int = 0) =
            "kafka_consumergroup_lag{consumergroup=\"notification-routing\",topic=\"ai.summary.created\",partition=\"$partition\"}"

        fun offset(topic: String, partition: Int = 0) =
            "kafka_topic_partition_current_offset{topic=\"$topic\",partition=\"$partition\"}"

        /** 메시지 셋이 들어온 topic의 값이 20분부터 10분 동안 없다가 [valueAfter]로 돌아온 상태를 만드는 함수. */
        fun dltOffsetGap(valueAfter: Int) = mapOf(
            offset(AI_DLT_TOPIC) to gauge { if (it in 20..29) null else if (it < 20) 3 else valueAfter }
        )

        fun members(group: String) = "kafka_consumergroup_members{consumergroup=\"$group\"}"

        fun processed(result: String) = "spring_kafka_listener_seconds_count{result=\"$result\",$AI_SERVICE}"

        val SUMMARY_LAG_ALERT = listOf(mapOf("consumergroup" to "notification-routing", "topic" to "ai.summary.created"))

        fun absent(group: String) = mapOf("consumergroup" to group)

        /** 10분부터 [lost]의 값만 [after]로 바뀌고 나머지 소비 그룹에는 소비자가 있는 상태를 만드는 함수. */
        fun consumerLost(lost: String, after: Int?) = CONSUMER_GROUPS.associate { group ->
            members(group) to gauge { if (group == lost && it >= 10) after else 1 }
        } + (SUMMARY_TOPIC to constant(5))

        val CONSUMER_GROUPS = listOf(
            "story-service", "story-service-split-request", "ai-service", "notification-routing", "notification-service",
            "notification-worker", "notification-worker-dlt"
        )

        /** 10분부터 broker가 응답하지 않는 상태. */
        val BROKER_DOWN = mapOf(
            EXPORTER_UP to constant(1), SUMMARY_TOPIC to gauge { if (it < 10) 5 else null },
            members("notification-routing") to gauge { if (it < 10) 1 else null }
        )

        val AI_DLT_ALERT = listOf(mapOf("topic" to AI_DLT_TOPIC))
        val ASSEMBLY_DLT_ALERT = listOf(mapOf("topic" to ASSEMBLY_DLT_TOPIC))

        /** 10분부터 MySQL의 값만 [after]로 바뀌는 상태를 만드는 함수. */
        fun mysqlLost(after: Int?) = mapOf(MYSQL_UP to gauge { if (it < 10) 1 else after }, REDIS_UP to constant(1))

        val AI_SERVICE_DOWN = mapOf("up{$AI_SERVICE}" to gauge { if (it < 20) 1 else 0 })

        val INFERENCE_DOWN = mapOf(inferenceCall("EMBEDDING", "failed", "INFERENCE_TIMEOUT") to counter { if (it >= 50) 1 else 0 })
        val SUMMARY_BLOCKED = mapOf(
            SUMMARY_POSTPONED to counter { if (it >= 50 && it % 5 == 0) 1 else 0 },
            SUMMARY_STEPS to constant(0)
        )
        val CONSUMER_STUCK = mapOf(
            processed("failure") to gauge { if (it < 21) null else 1 + 2 * (it - 21) },
            processed("success") to constant(5)
        )

        val CASES = listOf(
            AlertRuleCase("kachi-service-down", "2분째 응답하지 않음", AI_SERVICE_DOWN, 22, listOf(mapOf("job" to "ai-service", "instance" to "ai-service"))),
            AlertRuleCase("kachi-service-down", "응답하지 않은 지 1분", AI_SERVICE_DOWN, 21, QUIET),

            AlertRuleCase("kachi-browser-request-failing", "10분 동안 다섯 번 실패함", browserFailures(failures = 5, succeeded = 1), 26, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "10분 동안 네 번 실패함", browserFailures(failures = 4, succeeded = 1), 26, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "다섯 번 실패했지만 전체의 5%가 안 됨", browserFailures(failures = 5, succeeded = 10), 26, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "실패한 지 10분이 지남", browserFailures(failures = 5, succeeded = 1), 36, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "처음 생긴 시계열이 이미 다섯 번 실패함", mapOf(browserRequest(502) to appearedWith(5), uptime(GATEWAY) to aging()), 40, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "뜨자마자 다섯 번 실패함", mapOf(browserRequest(502) to appearedWith(5), uptime(GATEWAY) to gauge { if (it < 39) null else (it - 39) * 60 + 30 }), 40, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "오래전에 실패했고 지표를 6분 동안 읽지 못함", oldBrowserFailures { it !in 28..33 }, 42, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "다섯 번 실패하고 다시 뜸", browserFailuresAroundRestart(before = 5, after = 0), 33, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "다시 뜨기 전에 세 번, 뒤에 두 번 실패함", browserFailuresAroundRestart(before = 3, after = 2), 33, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "다시 뜨기 전에 두 번, 뒤에 두 번 실패함", browserFailuresAroundRestart(before = 2, after = 2), 33, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "빨리 다시 떠 앞뒤로 세 번씩 실패함", browserFailuresAroundQuickRestart(failures = 3), 33, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "빨리 다시 떠 앞뒤로 두 번씩 실패함", browserFailuresAroundQuickRestart(failures = 2), 33, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "Prometheus와 함께 다시 떠 스무 번 실패함", browserFailuresAfterOutage(failures = 20), 26, ONE_ALERT),
            AlertRuleCase("kachi-browser-request-failing", "Prometheus와 함께 다시 떠 네 번 실패함", browserFailuresAfterOutage(failures = 4), 26, QUIET),
            AlertRuleCase("kachi-browser-request-failing", "오래전에 실패했고 Prometheus가 지표를 처음 읽음", oldBrowserFailures { it >= 39 }, 41, QUIET),

            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 뒤 첫 scrape", mapOf(DISPATCH_DEAD to onceAt(20)), 21, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 지 5분 안", mapOf(DISPATCH_DEAD to onceAt(20)), 25, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "DEAD로 끝난 지 5분이 지남", mapOf(DISPATCH_DEAD to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-dispatch-dead", "기동 5분 안, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(DISPATCH_DEAD), 43, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-dead", "기동 5분 뒤, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(DISPATCH_DEAD), 44, QUIET),

            AlertRuleCase("kachi-dispatch-outcome-unknown", "결과 불명으로 끝난 뒤 첫 scrape", mapOf(DISPATCH_OUTCOME_UNKNOWN to onceAt(20)), 21, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-outcome-unknown", "결과 불명으로 끝난 지 5분 안", mapOf(DISPATCH_OUTCOME_UNKNOWN to onceAt(20)), 25, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-outcome-unknown", "결과 불명으로 끝난 지 5분이 지남", mapOf(DISPATCH_OUTCOME_UNKNOWN to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-dispatch-outcome-unknown", "기동 5분 안, 첫 scrape 전의 결과 불명", raisedBeforeFirstScrape(DISPATCH_OUTCOME_UNKNOWN), 43, listOf(mapOf("channel" to "SLACK"))),
            AlertRuleCase("kachi-dispatch-outcome-unknown", "기동 5분 뒤, 첫 scrape 전의 결과 불명", raisedBeforeFirstScrape(DISPATCH_OUTCOME_UNKNOWN), 44, QUIET),

            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 뒤 첫 scrape", mapOf(RECOVERY_DEAD to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 지 5분 안", mapOf(RECOVERY_DEAD to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "회수가 DEAD로 끝난 지 5분이 지남", mapOf(RECOVERY_DEAD to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-recovery-dead", "기동 5분 안, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(RECOVERY_DEAD), 43, ONE_ALERT),
            AlertRuleCase("kachi-recovery-dead", "기동 5분 뒤, 첫 scrape 전의 DEAD", raisedBeforeFirstScrape(RECOVERY_DEAD), 44, QUIET),

            AlertRuleCase("kachi-dispatch-dlt", "도착한 뒤 첫 scrape", mapOf(DLT_PERSISTED to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "도착한 지 5분 안", mapOf(DLT_PERSISTED to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "도착한 지 5분이 지남", mapOf(DLT_PERSISTED to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-dispatch-dlt", "기동 5분 안, 첫 scrape 전의 도착", raisedBeforeFirstScrape(DLT_PERSISTED), 43, ONE_ALERT),
            AlertRuleCase("kachi-dispatch-dlt", "기동 5분 뒤, 첫 scrape 전의 도착", raisedBeforeFirstScrape(DLT_PERSISTED), 44, QUIET),

            AlertRuleCase("kachi-collection-stopped", "마지막 수집이 끝난 지 46분", mapOf(COLLECTION_RUN to onceAt(39), uptime(COLLECTOR_SERVICE) to aging()), 86, ONE_ALERT),
            AlertRuleCase("kachi-collection-stopped", "마지막 수집이 끝난 지 45분", mapOf(COLLECTION_RUN to onceAt(39), uptime(COLLECTOR_SERVICE) to aging()), 85, QUIET),
            AlertRuleCase("kachi-collection-stopped", "수집이 돎", mapOf(COLLECTION_RUN to everyCollection(), uptime(COLLECTOR_SERVICE) to aging()), 130, QUIET),
            AlertRuleCase("kachi-collection-stopped", "기동한 지 45분, 끝난 수집 없음", mapOf(COLLECTION_RUN to constant(0), uptime(COLLECTOR_SERVICE) to aging()), 45, QUIET),
            AlertRuleCase(
                "kachi-collection-stopped", "서비스가 죽음",
                mapOf(COLLECTION_RUN to gauge { if (it < 50) 0 else null }, uptime(COLLECTOR_SERVICE) to gauge { if (it < 50) it * 60 else null }),
                60, QUIET
            ),

            AlertRuleCase(
                "kachi-provider-failing", "실행마다 한 provider가 실패함",
                mapOf(providerFailure("NAVER") to everyCollection(), providerFailure("GOOGLE") to constant(0), COLLECTION_PARTIAL_RUN to everyCollection()),
                25, listOf(mapOf("provider" to "NAVER"))
            ),
            AlertRuleCase("kachi-provider-failing", "실행마다 실패한 지 14분", mapOf(providerFailure("NAVER") to everyCollection(), COLLECTION_PARTIAL_RUN to everyCollection()), 24, QUIET),
            AlertRuleCase("kachi-provider-failing", "세 번에 두 번 실패함", mapOf(providerFailure("NAVER") to counter { if (it % 30 == 19 || it % 30 == 29) 1 else 0 }, COLLECTION_PARTIAL_RUN to everyCollection()), 120, QUIET),
            AlertRuleCase("kachi-provider-failing", "기동 뒤 첫 실행만 실패함", mapOf(providerFailure("NAVER") to onceAt(9), COLLECTION_PARTIAL_RUN to everyCollection()), 25, QUIET),

            AlertRuleCase(
                "kachi-inference-failing", "서킷이 열림과 반열림을 오감",
                mapOf(
                    inferenceCall("EMBEDDING", "failed", "INFERENCE_TIMEOUT") to counter { 1 + it % 2 },
                    inferenceCall("EMBEDDING", "not_permitted", "INFERENCE_NOT_PERMITTED") to counter { it % 2 },
                    inferenceCall("EMBEDDING", "success", "NONE") to constant(50),
                    inferenceCall("JUDGE", "success", "NONE") to counter { 1 }
                ),
                30, listOf(mapOf("target" to "EMBEDDING"))
            ),
            AlertRuleCase(
                "kachi-inference-failing", "호출이 없다가 9분 실패하고 회복함",
                mapOf(
                    inferenceCall("EMBEDDING", "failed", "INFERENCE_TIMEOUT") to counter { if (it in 50..58) 1 else 0 },
                    inferenceCall("EMBEDDING", "success", "NONE") to onceAt(59)
                ),
                62, QUIET
            ),
            AlertRuleCase("kachi-inference-failing", "호출이 없다가 11분 동안 실패만 함", INFERENCE_DOWN, 62, listOf(mapOf("target" to "EMBEDDING"))),
            AlertRuleCase("kachi-inference-failing", "호출이 없다가 10분 동안 실패만 함", INFERENCE_DOWN, 61, QUIET),
            AlertRuleCase("kachi-inference-failing", "입력이 비어 실패함", mapOf(inferenceCall("EMBEDDING", "failed", "INFERENCE_INPUT_EMPTY") to counter { 1 }), 30, QUIET),

            AlertRuleCase("kachi-summary-late", "요약할 시각이 10분 넘게 지난 채 10분이 더 지남", mapOf(SUMMARY_DUE_LAG to aging()), 21, ONE_ALERT),
            AlertRuleCase("kachi-summary-late", "요약할 시각이 10분 넘게 지난 채 9분이 더 지남", mapOf(SUMMARY_DUE_LAG to aging()), 20, QUIET),
            AlertRuleCase("kachi-summary-late", "15분 밀렸다가 따라잡음", mapOf(SUMMARY_DUE_LAG to gauge { it % 16 * 60 }), 60, QUIET),

            AlertRuleCase(
                "kachi-summary-failing", "10분마다 다시 시도해도 미뤄짐",
                mapOf(SUMMARY_POSTPONED to everyRetry(), SUMMARY_STEPS to constant(40)),
                60, ONE_ALERT
            ),
            AlertRuleCase(
                "kachi-summary-failing", "호출은 성공하지만 저장하지 못해 미뤄짐",
                mapOf(SUMMARY_POSTPONED to everyRetry(), summaryCall("success", "NONE") to everyRetry(), SUMMARY_STEPS to constant(40)),
                60, ONE_ALERT
            ),
            AlertRuleCase(
                "kachi-summary-failing", "미뤄지는 story가 있지만 다른 story는 요약함",
                mapOf(SUMMARY_POSTPONED to everyRetry(), SUMMARY_STEPS to counter { if (it % 20 == 0) 1 else 0 }),
                60, QUIET
            ),
            AlertRuleCase(
                "kachi-summary-failing", "호출이 없다가 20분 막히고 회복함",
                mapOf(SUMMARY_POSTPONED to counter { if (it in listOf(50, 55, 60, 65)) 1 else 0 }, SUMMARY_STEPS to onceAt(70)),
                78, QUIET
            ),
            AlertRuleCase("kachi-summary-failing", "호출이 없다가 25분 동안 막힘", SUMMARY_BLOCKED, 76, ONE_ALERT),
            AlertRuleCase("kachi-summary-failing", "호출이 없다가 24분 동안 막힘", SUMMARY_BLOCKED, 75, QUIET),

            AlertRuleCase("kachi-pending-abandoned", "130분을 넘긴 지 10분", mapOf(PENDING_AGE to gauge { 7_200 + it * 60 }), 21, ONE_ALERT),
            AlertRuleCase("kachi-pending-abandoned", "130분을 넘긴 지 9분", mapOf(PENDING_AGE to gauge { 7_200 + it * 60 }), 20, QUIET),
            AlertRuleCase("kachi-pending-abandoned", "되돌린 오래된 기사를 8분 뒤 요약함", mapOf(PENDING_AGE to gauge { if (it in 20..28) 90_000 else 0 }), 40, QUIET),

            AlertRuleCase("kachi-quarantine-unattended", "하루가 지남", mapOf(QUARANTINE_AGE to constant(86_460)), 5, ONE_ALERT),
            AlertRuleCase("kachi-quarantine-unattended", "하루가 되기 1분 전", mapOf(QUARANTINE_AGE to constant(86_340)), 5, QUIET),

            AlertRuleCase("kachi-exclusion-unattended", "하루가 지남", mapOf(UNREVIEWED_AGE to constant(86_460)), 5, ONE_ALERT),
            AlertRuleCase("kachi-exclusion-unattended", "하루가 되기 1분 전", mapOf(UNREVIEWED_AGE to constant(86_340)), 5, QUIET),

            AlertRuleCase("kachi-split-unanswered", "10분 넘게 응답이 없음", mapOf(SPLIT_PENDING_AGE to aging()), 12, ONE_ALERT),
            AlertRuleCase("kachi-split-unanswered", "응답을 10분 기다림", mapOf(SPLIT_PENDING_AGE to aging()), 10, QUIET),

            AlertRuleCase(
                "kachi-llm-defective", "인증 실패로 한 모델을 뺌",
                mapOf(modelBlocked(GROQ, "provider_hold") to gauge { if (it < 10) 0 else 1 }, modelBlocked(MISTRAL, "provider_hold") to constant(0)),
                11, listOf(mapOf("model" to GROQ))
            ),
            AlertRuleCase("kachi-llm-defective", "호출 한도로 잠시 막힘", mapOf(modelBlocked(GROQ, "cooldown") to constant(1), modelBlocked(GROQ, "model_hold") to constant(0)), 30, QUIET),
            AlertRuleCase("kachi-llm-defective", "입력 하나가 잘림", mapOf(inputTruncated(GROQ) to onceAt(20)), 23, listOf(mapOf("model" to GROQ))),
            AlertRuleCase("kachi-llm-defective", "token 수를 계속 보고하지 않음", mapOf(usageUnknown(GROQ) to everyRetry()), 60, listOf(mapOf("model" to GROQ))),
            AlertRuleCase("kachi-llm-defective", "token 수를 한 번 보고하지 않음", mapOf(usageUnknown(GROQ) to onceAt(20)), 23, QUIET),

            AlertRuleCase("kachi-story-event-stuck", "한 topic의 재시도가 5분을 넘김", mapOf(storyRetryAge("story.split") to aging(), storyRetryAge("story.merged") to constant(0)), 6, listOf(mapOf("topic" to "story.split"))),
            AlertRuleCase("kachi-story-event-stuck", "재시도한 지 5분", mapOf(storyRetryAge("story.split") to aging()), 5, QUIET),

            AlertRuleCase("kachi-outbox-late", "한 서비스가 10분 넘게 내보내지 못함", mapOf(COLLECTOR_OUTBOX_AGE to aging(), AI_OUTBOX_AGE to constant(0)), 12, listOf(mapOf("job" to "collector-service"))),
            AlertRuleCase("kachi-outbox-late", "10분을 기다림", mapOf(COLLECTOR_OUTBOX_AGE to aging()), 10, QUIET),
            AlertRuleCase("kachi-outbox-late", "긴 LLM 호출 뒤 바로 나감", mapOf(AI_OUTBOX_AGE to gauge { if (it % 4 == 2) 280 else 0 }), 38, QUIET),

            AlertRuleCase("kachi-outbox-dead", "발행을 포기함", mapOf(AI_OUTBOX_DEAD to gauge { if (it < 6) 0 else 2 }), 7, listOf(mapOf("job" to "ai-service"))),
            AlertRuleCase("kachi-outbox-dead", "발행을 포기한 뒤 첫 scrape", mapOf(AI_OUTBOX_DEAD to gauge { if (it < 6) 0 else 2 }), 6, QUIET),
            AlertRuleCase("kachi-outbox-dead", "복구함", mapOf(AI_OUTBOX_DEAD to gauge { if (it in 6..15) 2 else 0 }), 16, QUIET),

            AlertRuleCase("kachi-message-dlt", "보낸 뒤 첫 scrape", mapOf(offset(AI_DLT_TOPIC) to onceAt(20)), 21, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 지 5분 안", mapOf(offset(AI_DLT_TOPIC) to onceAt(20)), 25, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 지 5분이 지남", mapOf(offset(AI_DLT_TOPIC) to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-message-dlt", "partition 둘 가운데 하나에 보냄", mapOf(offset(AI_DLT_TOPIC) to constant(3), offset(AI_DLT_TOPIC, partition = 1) to onceAt(20)), 21, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "두 topic에 보냄", mapOf(offset(AI_DLT_TOPIC) to onceAt(20), offset(ASSEMBLY_DLT_TOPIC) to onceAt(20)), 21, AI_DLT_ALERT + ASSEMBLY_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "예전에 보낸 메시지만 있음", mapOf(offset(AI_DLT_TOPIC) to constant(3)), 30, QUIET),
            AlertRuleCase("kachi-message-dlt", "첫 메시지와 함께 topic이 생김", mapOf(offset(AI_DLT_TOPIC) to appearedWith(1)), 39, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "빈 topic이 생김", mapOf(offset(AI_DLT_TOPIC) to appearedWith(0)), 39, QUIET),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 보냄", dltOffsetGap(valueAfter = 4), 30, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 보내지 않음", dltOffsetGap(valueAfter = 3), 30, QUIET),
            AlertRuleCase("kachi-message-dlt", "Kafka를 비운 뒤 첫 메시지를 보냄", dltOffsetGap(valueAfter = 1), 30, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "Kafka를 비운 뒤 빈 topic이 생김", dltOffsetGap(valueAfter = 0), 30, QUIET),
            AlertRuleCase("kachi-message-dlt", "알리지 않는 topic에 보냄", mapOf(offset("notification.routing.dlt") to onceAt(20)), 21, QUIET),

            AlertRuleCase("kachi-routing-dlt", "포기한 뒤 첫 scrape", mapOf(ROUTING_DLT to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "포기한 지 5분 안", mapOf(ROUTING_DLT to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "포기한 지 5분이 지남", mapOf(ROUTING_DLT to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-routing-dlt", "기동 5분 안, 첫 scrape 전의 포기", raisedBeforeFirstScrape(ROUTING_DLT, ROUTING), 43, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "기동 5분 뒤, 첫 scrape 전의 포기", raisedBeforeFirstScrape(ROUTING_DLT, ROUTING), 44, QUIET),

            AlertRuleCase("kachi-routing-stuck", "한 종류의 재시도가 5분을 넘김", mapOf(routingRetryAge("SUMMARY") to aging(), routingRetryAge("QUARANTINE") to constant(0)), 6, listOf(mapOf("kind" to "SUMMARY"))),
            AlertRuleCase("kachi-routing-stuck", "재시도한 지 5분", mapOf(routingRetryAge("SUMMARY") to aging()), 5, QUIET),
            AlertRuleCase("kachi-routing-stuck", "4분 만에 성공함", mapOf(routingRetryAge("SUMMARY") to gauge { it % 5 * 60 }), 38, QUIET),

            AlertRuleCase("kachi-request-failed", "읽을 수 없는 요청 하나", mapOf(requested("kafka", "invalid") to appearedWith(1)), 39, ONE_ALERT),
            AlertRuleCase("kachi-request-failed", "읽을 수 없는 요청이 온 지 5분이 지남", mapOf(requested("kafka", "invalid") to appearedWith(1)), 44, QUIET),
            AlertRuleCase("kachi-request-failed", "세 번 실패함", mapOf(requested("kafka", "failed") to appearedWith(3)), 39, ONE_ALERT),
            AlertRuleCase("kachi-request-failed", "두 번 실패하고 풀림", mapOf(requested("kafka", "failed") to appearedWith(2)), 39, QUIET),
            AlertRuleCase("kachi-request-failed", "HTTP 요청이 잘못됨", mapOf(requested("http", "invalid") to appearedWith(1)), 39, QUIET),

            AlertRuleCase("kachi-notification-stuck", "한 상태에 5분 넘게 멈춤", mapOf(inProgressAge("RETRY_WAIT") to aging(), inProgressAge("PROCESSING") to gauge { it % 3 * 10 }), 7, listOf(mapOf("status" to "RETRY_WAIT"))),
            AlertRuleCase("kachi-notification-stuck", "5분을 머묾", mapOf(inProgressAge("RETRY_WAIT") to aging()), 5, QUIET),

            AlertRuleCase("kachi-consumer-late", "30분 동안 다 처리하지 못함", mapOf(lag() to gauge { if (it < 11) 0 else 5 }), 41, SUMMARY_LAG_ALERT),
            AlertRuleCase("kachi-consumer-late", "다 처리하지 못한 지 29분", mapOf(lag() to gauge { if (it < 11) 0 else 5 }), 40, QUIET),
            AlertRuleCase("kachi-consumer-late", "가끔 다 처리함", mapOf(lag() to gauge { if (it % 6 == 5) 0 else 5 }), 60, QUIET),
            AlertRuleCase("kachi-consumer-late", "commit한 적 없는 partition이 함께 있음", mapOf(lag() to constant(1), lag(partition = 1) to constant(-1)), 40, SUMMARY_LAG_ALERT),

            AlertRuleCase("kachi-consumer-absent", "한 그룹의 소비자가 없어진 지 5분", consumerLost("notification-worker-dlt", after = 0), 15, listOf(absent("notification-worker-dlt"))),
            AlertRuleCase("kachi-consumer-absent", "한 그룹의 소비자가 없어진 지 4분", consumerLost("notification-worker-dlt", after = 0), 14, QUIET),
            AlertRuleCase("kachi-consumer-absent", "Kafka가 소비자 없는 그룹을 지움", consumerLost("notification-routing", after = null), 60, listOf(absent("notification-routing"))),
            AlertRuleCase("kachi-consumer-absent", "broker가 죽음", BROKER_DOWN, 60, QUIET),

            AlertRuleCase("kachi-kafka-unreadable", "broker가 죽은 지 2분", BROKER_DOWN, 12, listOf(mapOf("job" to "kafka-exporter", "instance" to "kafka-exporter"))),
            AlertRuleCase("kachi-kafka-unreadable", "broker가 죽은 지 1분", BROKER_DOWN, 11, QUIET),
            AlertRuleCase("kachi-kafka-unreadable", "exporter가 죽음", mapOf(EXPORTER_UP to constant(0)), 60, QUIET),

            AlertRuleCase("kachi-store-unreachable", "MySQL에 접속하지 못한 지 2분", mysqlLost(after = 0), 12, listOf(mapOf("store" to "MySQL"))),
            AlertRuleCase("kachi-store-unreachable", "MySQL에 접속하지 못한 지 1분", mysqlLost(after = 0), 11, QUIET),
            AlertRuleCase("kachi-store-unreachable", "exporter가 죽음", mysqlLost(after = null), 60, QUIET),

            AlertRuleCase("kachi-consumer-failing", "메시지 하나에 걸린 지 26분", CONSUMER_STUCK, 47, listOf(mapOf("job" to "ai-service"))),
            AlertRuleCase("kachi-consumer-failing", "메시지 하나에 걸린 지 25분", CONSUMER_STUCK, 46, QUIET),
            AlertRuleCase("kachi-consumer-failing", "20분 실패하고 회복함", mapOf(processed("failure") to gauge { if (it < 21) null else 1 + minOf(it - 21, 20) }), 47, QUIET),

            AlertRuleCase("kachi-backlog-unmeasured", "한 측정이 5분 넘게 멈춤", mapOf(AI_OUTBOX_MEASURED to aging(), AI_STORY_MEASURED to gauge { minOf(it, 10) * 60 }, uptime(AI_SERVICE) to aging()), 17, listOf(mapOf("job" to "ai-service"))),
            AlertRuleCase("kachi-backlog-unmeasured", "한 측정을 한 번도 읽지 못함", mapOf(AI_OUTBOX_MEASURED to aging(), uptime(AI_SERVICE) to aging()), 7, listOf(mapOf("job" to "ai-service"))),
            AlertRuleCase("kachi-backlog-unmeasured", "모두 읽음", mapOf(AI_OUTBOX_MEASURED to aging(), AI_STORY_MEASURED to aging(), uptime(AI_SERVICE) to aging()), 40, QUIET),
            AlertRuleCase("kachi-backlog-unmeasured", "기동한 지 5분, 읽은 측정 없음", mapOf(uptime(AI_SERVICE) to aging()), 5, QUIET),
            AlertRuleCase(
                "kachi-backlog-unmeasured", "서비스가 죽음",
                mapOf(AI_OUTBOX_MEASURED to gauge { if (it < 20) it * 60 else null }, AI_STORY_MEASURED to gauge { if (it < 20) it * 60 else null }, uptime(AI_SERVICE) to gauge { if (it < 20) it * 60 else null }),
                40, QUIET
            )
        )
    }
}

package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.AlertRuleCase
import me.rgunny.kachi.e2e.support.aging
import me.rgunny.kachi.e2e.support.constant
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

        /** 프로세스의 시작 시각(epoch 초). 두 값은 재기동 전과 뒤의 프로세스를 구분한다. */
        const val FIRST_START = 1_000
        const val SECOND_START = 5_000

        /** 시계열을 내는 서비스를 나타내는 label. */
        const val AI_SERVICE = "job=\"ai-service\",instance=\"ai-service\""
        const val COLLECTOR_SERVICE = "job=\"collector-service\",instance=\"collector-service\""
        const val ROUTING = "job=\"notification-routing\",instance=\"notification-routing\""
        const val STORY_SERVICE = "job=\"story-service\",instance=\"story-service\""
        const val WORKER = "job=\"notification-worker\",instance=\"notification-worker\""

        const val DISPATCH_DEAD = "kachi_notification_dispatch_total{result=\"dead\",channel=\"SLACK\",$WORKER}"
        const val RECOVERY_DEAD = "kachi_notification_processing_recovery_total{result=\"dead\",$WORKER}"
        const val DLT_PERSISTED = "kachi_notification_dlt_persist_total{result=\"persisted\",$WORKER}"
        const val AI_DLT = "kachi_ai_dlt_total{$AI_SERVICE}"
        const val ARTICLE_DLT = "kachi_story_dlt_total{message=\"article\",$STORY_SERVICE}"
        const val SPLIT_REQUEST_DLT = "kachi_story_dlt_total{message=\"split_request\",$STORY_SERVICE}"
        const val ROUTING_DLT = "kachi_notification_routing_dlt_total{$ROUTING}"

        /** broker가 살아 있으면 늘 나오는 시계열. */
        const val SUMMARY_TOPIC = "kafka_topic_partition_current_offset{topic=\"ai.summary.created\",partition=\"0\"}"
        const val EXPORTER_UP = "up{job=\"kafka-exporter\",instance=\"kafka-exporter\"}"

        const val COLLECTION_RUN = "kachi_collector_run_total{result=\"succeeded\"}"
        const val COLLECTION_PARTIAL_RUN = "kachi_collector_run_total{result=\"partially_failed\"}"
        const val PENDING_AGE = "kachi_ai_story_pending_oldest_age_seconds"
        const val QUARANTINE_AGE = "kachi_ai_story_quarantine_oldest_age_seconds"
        const val COLLECTOR_OUTBOX_AGE = "kachi_collector_outbox_pending_oldest_age_seconds{$COLLECTOR_SERVICE}"
        const val AI_OUTBOX_AGE = "kachi_ai_outbox_pending_oldest_age_seconds{$AI_SERVICE}"
        const val AI_OUTBOX_DEAD = "kachi_ai_outbox_dead_count{$AI_SERVICE}"
        const val AI_OUTBOX_MEASURED = "kachi_ai_outbox_backlog_last_success_timestamp_seconds{$AI_SERVICE}"
        const val AI_STORY_MEASURED = "kachi_ai_story_backlog_last_success_timestamp_seconds{$AI_SERVICE}"

        /** [minute]분에 한 번 올라 다음 분의 scrape부터 보이는 counter를 만드는 함수. */
        fun onceAt(minute: Int) = counter { if (it == minute) 1 else 0 }

        /** 39분에 뜬 프로세스의 실행 시간과 첫 scrape 전에 이미 한 번 오른 counter를 만드는 함수. */
        fun raisedBeforeFirstScrape(series: String, service: String = WORKER) = mapOf(
            series to gauge { if (it < 39) null else 1 },
            uptime(service) to gauge { if (it < 39) null else (it - 39) * 60 + 30 },
            startTime(service) to gauge { if (it < 39) null else SECOND_START }
        )

        /** 하나를 센 프로세스가 38분에 꺼지고 39분에 다시 떠 첫 scrape 전에 또 하나를 센 상태를 만드는 함수. */
        fun raisedAgainAfterRestart(series: String, service: String) = mapOf(
            series to gauge { if (it == 38) null else 1 },
            uptime(service) to gauge { if (it < 38) it * 60 else if (it == 38) null else (it - 39) * 60 + 30 },
            startTime(service) to gauge { if (it < 38) FIRST_START else if (it == 38) null else SECOND_START }
        )

        /** 38분에 꺼진 프로세스가 39분에 0부터 다시 세는 상태를 만드는 함수. */
        fun resetByRestart(series: String, service: String) = mapOf(
            series to gauge { if (it < 38) 1 else if (it == 38) null else 0 },
            uptime(service) to gauge { if (it < 38) it * 60 else if (it == 38) null else (it - 39) * 60 + 30 },
            startTime(service) to gauge { if (it < 38) FIRST_START else if (it == 38) null else SECOND_START }
        )

        /** 셋을 센 프로세스의 수집만 20분부터 10분 끊긴 상태를 만드는 함수. */
        fun collectionGap(series: String, service: String, valueAfter: Int = 3) = mapOf(
            series to gauge { if (it in 20..29) null else if (it < 20) 3 else valueAfter },
            uptime(service) to gauge { if (it in 20..29) null else it * 60 },
            startTime(service) to gauge { if (it in 20..29) null else FIRST_START }
        )

        /** 다섯을 센 프로세스가 수집이 끊긴 20분부터 10분 사이에 다시 떠 [valueAfter]를 센 상태를 만드는 함수. */
        fun restartInCollectionGap(series: String, service: String, valueAfter: Int) = mapOf(
            series to gauge { if (it in 20..29) null else if (it < 20) 5 else valueAfter },
            startTime(service) to gauge { if (it in 20..29) null else if (it < 20) FIRST_START else SECOND_START }
        )

        /** 셋을 센 프로세스가 20분에 하나를 더 센 직후 꺼진 상태를 만드는 함수([restarted]면 21분에 0부터 다시 셈). */
        fun stoppedAfterRaise(series: String, service: String, restarted: Boolean) = mapOf(
            series to gauge { if (it < 20) 3 else if (it == 20) 4 else if (restarted) 0 else null },
            startTime(service) to gauge { if (it <= 20) FIRST_START else if (restarted) SECOND_START else null }
        )

        /** 수집 주기 10분마다 한 번 오르는 counter를 만드는 함수. */
        fun everyCollection() = counter { if (it % 10 == 9) 1 else 0 }

        /** 주기 요약 5분마다 한 번 오르는 counter를 만드는 함수. */
        fun everySummaryRun() = counter { if (it % 5 == 4) 1 else 0 }

        /** 39분에 처음 생긴 counter를 만드는 함수. */
        fun appearedWith(value: Int) = gauge { if (it < 39) null else value }

        fun uptime(service: String) = "process_uptime_seconds{$service}"

        fun startTime(service: String) = "process_start_time_seconds{$service}"

        /** 꺼지지 않은 두 서비스의 시작 시각. */
        val STARTED_ONCE = mapOf(startTime(AI_SERVICE) to constant(FIRST_START), startTime(STORY_SERVICE) to constant(FIRST_START))

        fun providerFailure(provider: String) = "kachi_collector_provider_call_total{result=\"failed\",provider=\"$provider\"}"

        fun inferenceCall(target: String, result: String, code: String) =
            "kachi_story_inference_call_total{target=\"$target\",result=\"$result\",failure_code=\"$code\"}"

        fun summaryCall(result: String, code: String) =
            "kachi_ai_llm_call_total{use=\"STORY_SUMMARY\",result=\"$result\",failure_code=\"$code\"}"

        fun summaryRun(result: String) = "kachi_ai_story_summary_run_total{result=\"$result\"}"

        fun requested(source: String, result: String) = "kachi_notification_request_total{source=\"$source\",result=\"$result\"}"

        fun inProgressAge(status: String) = "kachi_notification_in_progress_oldest_age_seconds{status=\"$status\"}"

        fun lag(partition: Int = 0) =
            "kafka_consumergroup_lag{consumergroup=\"notification-routing\",topic=\"ai.summary.created\",partition=\"$partition\"}"

        fun members(group: String) = "kafka_consumergroup_members{consumergroup=\"$group\"}"

        fun processed(result: String) = "spring_kafka_listener_seconds_count{result=\"$result\",$AI_SERVICE}"

        val SUMMARY_LAG_ALERT = listOf(mapOf("consumergroup" to "notification-routing", "topic" to "ai.summary.created"))

        fun absent(group: String) = mapOf("consumergroup" to group)

        /** 10분부터 [lost]의 값만 [after]로 바뀌고 나머지 소비 그룹에는 소비자가 있는 상태를 만드는 함수. */
        fun consumerLost(lost: String, after: Int?) = CONSUMER_GROUPS.associate { group ->
            members(group) to gauge { if (group == lost && it >= 10) after else 1 }
        } + (SUMMARY_TOPIC to constant(5))

        val CONSUMER_GROUPS = listOf(
            "story-service", "ai-service", "notification-routing", "notification-service", "notification-worker", "notification-worker-dlt"
        )

        /** 10분부터 broker가 응답하지 않는 상태. */
        val BROKER_DOWN = mapOf(
            EXPORTER_UP to constant(1), SUMMARY_TOPIC to gauge { if (it < 10) 5 else null },
            members("notification-routing") to gauge { if (it < 10) 1 else null }
        )

        val AI_SERVICE_DOWN = mapOf("up{$AI_SERVICE}" to gauge { if (it < 20) 1 else 0 })

        val STORY_DLT_ALERT = listOf(mapOf("job" to "story-service"))
        val AI_DLT_ALERT = listOf(mapOf("job" to "ai-service"))

        val INFERENCE_DOWN = mapOf(inferenceCall("EMBEDDING", "failed", "INFERENCE_TIMEOUT") to counter { if (it >= 50) 1 else 0 })
        val SUMMARY_BLOCKED = mapOf(
            summaryCall("failed", "LLM_RATE_LIMITED") to constant(0),
            summaryCall("success", "NONE") to constant(0),
            summaryRun("aborted") to counter { if (it >= 50 && it % 5 == 0) 1 else 0 }
        )
        val CONSUMER_STUCK = mapOf(
            processed("failure") to gauge { if (it < 21) null else 1 + 2 * (it - 21) },
            processed("success") to constant(5)
        )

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

            AlertRuleCase("kachi-summary-late", "130분을 넘김", mapOf(PENDING_AGE to aging()), 132, ONE_ALERT),
            AlertRuleCase("kachi-summary-late", "합쳐진 story가 130분을 기다림", mapOf(PENDING_AGE to aging()), 130, QUIET),

            AlertRuleCase(
                "kachi-summary-failing", "429가 되풀이됨",
                mapOf(
                    summaryCall("failed", "LLM_RATE_LIMITED") to counter { if (it % 15 == 4) 2 else 0 },
                    summaryCall("success", "NONE") to constant(40),
                    summaryRun("aborted") to counter { if (it % 15 == 9) 1 else 0 }
                ),
                60, ONE_ALERT
            ),
            AlertRuleCase(
                "kachi-summary-failing", "부를 모델이 없음",
                mapOf(summaryCall("failed", "LLM_UNAUTHORIZED") to constant(3), summaryCall("success", "NONE") to constant(40), summaryRun("aborted") to everySummaryRun()),
                60, ONE_ALERT
            ),
            AlertRuleCase(
                "kachi-summary-failing", "호출이 없다가 20분 막히고 회복함",
                mapOf(
                    summaryCall("failed", "LLM_RATE_LIMITED") to onceAt(50),
                    summaryCall("success", "NONE") to onceAt(70),
                    summaryRun("aborted") to counter { if (it in listOf(55, 60, 65)) 1 else 0 }
                ),
                78, QUIET
            ),
            AlertRuleCase("kachi-summary-failing", "호출이 없다가 25분 동안 막힘", SUMMARY_BLOCKED, 76, ONE_ALERT),
            AlertRuleCase("kachi-summary-failing", "호출이 없다가 24분 동안 막힘", SUMMARY_BLOCKED, 75, QUIET),
            AlertRuleCase("kachi-summary-failing", "한 story의 요청이 거부됨", mapOf(summaryCall("failed", "LLM_REQUEST_REJECTED") to everySummaryRun(), summaryRun("aborted") to constant(0)), 60, QUIET),
            AlertRuleCase("kachi-summary-failing", "한 story의 응답 형식이 틀림", mapOf(summaryCall("failed", "LLM_INVALID_RESPONSE") to everySummaryRun(), summaryRun("aborted") to constant(0)), 60, QUIET),

            AlertRuleCase("kachi-quarantine-unattended", "하루가 지남", mapOf(QUARANTINE_AGE to constant(86_460)), 5, ONE_ALERT),
            AlertRuleCase("kachi-quarantine-unattended", "하루가 되기 1분 전", mapOf(QUARANTINE_AGE to constant(86_340)), 5, QUIET),

            AlertRuleCase("kachi-outbox-late", "한 서비스가 10분 넘게 내보내지 못함", mapOf(COLLECTOR_OUTBOX_AGE to aging(), AI_OUTBOX_AGE to constant(0)), 12, listOf(mapOf("job" to "collector-service"))),
            AlertRuleCase("kachi-outbox-late", "10분을 기다림", mapOf(COLLECTOR_OUTBOX_AGE to aging()), 10, QUIET),
            AlertRuleCase("kachi-outbox-late", "긴 LLM 호출 뒤 바로 나감", mapOf(AI_OUTBOX_AGE to gauge { if (it % 4 == 2) 280 else 0 }), 38, QUIET),

            AlertRuleCase("kachi-outbox-dead", "발행을 포기함", mapOf(AI_OUTBOX_DEAD to gauge { if (it < 6) 0 else 2 }), 7, listOf(mapOf("job" to "ai-service"))),
            AlertRuleCase("kachi-outbox-dead", "발행을 포기한 뒤 첫 scrape", mapOf(AI_OUTBOX_DEAD to gauge { if (it < 6) 0 else 2 }), 6, QUIET),
            AlertRuleCase("kachi-outbox-dead", "복구함", mapOf(AI_OUTBOX_DEAD to gauge { if (it in 6..15) 2 else 0 }), 16, QUIET),

            AlertRuleCase("kachi-message-dlt", "기사를 보낸 뒤 첫 scrape", mapOf(ARTICLE_DLT to onceAt(20), SPLIT_REQUEST_DLT to constant(0), AI_DLT to constant(0)) + STARTED_ONCE, 21, STORY_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "기사와 분리 요청을 함께 보냄", mapOf(ARTICLE_DLT to onceAt(20), SPLIT_REQUEST_DLT to onceAt(20)) + STARTED_ONCE, 21, STORY_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "두 서비스가 함께 보냄", mapOf(ARTICLE_DLT to onceAt(20), AI_DLT to onceAt(20)) + STARTED_ONCE, 21, STORY_DLT_ALERT + AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 지 5분 안", mapOf(AI_DLT to onceAt(20)) + STARTED_ONCE, 25, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 지 5분이 지남", mapOf(AI_DLT to onceAt(20)) + STARTED_ONCE, 26, QUIET),
            AlertRuleCase("kachi-message-dlt", "기동 5분 안, 첫 scrape 전에 보냄", raisedBeforeFirstScrape(AI_DLT, AI_SERVICE), 43, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "기동 5분 뒤, 첫 scrape 전에 보냄", raisedBeforeFirstScrape(AI_DLT, AI_SERVICE), 44, QUIET),
            AlertRuleCase("kachi-message-dlt", "재기동 직후 보낸 수가 재기동 전의 누계와 같음", raisedAgainAfterRestart(AI_DLT, AI_SERVICE), 39, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "재기동 뒤 보낸 메시지 없음", resetByRestart(AI_DLT, AI_SERVICE), 39, QUIET),
            AlertRuleCase("kachi-message-dlt", "10분 끊긴 수집이 돌아온 직후", collectionGap(AI_DLT, AI_SERVICE), 30, QUIET),
            AlertRuleCase("kachi-message-dlt", "10분 끊긴 수집이 돌아온 지 4분", collectionGap(AI_DLT, AI_SERVICE), 34, QUIET),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 보냄, 수집이 돌아온 직후", collectionGap(AI_DLT, AI_SERVICE, valueAfter = 4), 30, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 보냄, 수집이 돌아온 지 5분", collectionGap(AI_DLT, AI_SERVICE, valueAfter = 4), 35, QUIET),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 재기동하고 보냄", restartInCollectionGap(AI_DLT, AI_SERVICE, valueAfter = 1), 30, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "수집이 끊긴 동안 재기동하고 보내지 않음", restartInCollectionGap(AI_DLT, AI_SERVICE, valueAfter = 0), 30, QUIET),
            AlertRuleCase("kachi-message-dlt", "보낸 직후 꺼짐", stoppedAfterRaise(AI_DLT, AI_SERVICE, restarted = false), 21, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 직후 재기동함", stoppedAfterRaise(AI_DLT, AI_SERVICE, restarted = true), 21, AI_DLT_ALERT),
            AlertRuleCase("kachi-message-dlt", "보낸 적이 있는 서비스가 꺼짐", mapOf(AI_DLT to gauge { if (it < 20) 3 else null }), 22, QUIET),

            AlertRuleCase("kachi-routing-dlt", "포기한 뒤 첫 scrape", mapOf(ROUTING_DLT to onceAt(20)), 21, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "포기한 지 5분 안", mapOf(ROUTING_DLT to onceAt(20)), 25, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "포기한 지 5분이 지남", mapOf(ROUTING_DLT to onceAt(20)), 26, QUIET),
            AlertRuleCase("kachi-routing-dlt", "기동 5분 안, 첫 scrape 전의 포기", raisedBeforeFirstScrape(ROUTING_DLT, ROUTING), 43, ONE_ALERT),
            AlertRuleCase("kachi-routing-dlt", "기동 5분 뒤, 첫 scrape 전의 포기", raisedBeforeFirstScrape(ROUTING_DLT, ROUTING), 44, QUIET),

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

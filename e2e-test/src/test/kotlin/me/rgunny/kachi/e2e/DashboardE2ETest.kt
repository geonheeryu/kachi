package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.DashboardQuery
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestGoogleAccount
import me.rgunny.kachi.e2e.support.TestKeyword
import me.rgunny.kachi.e2e.support.UserServiceClient
import me.rgunny.kachi.e2e.support.WebBrowser
import me.rgunny.kachi.e2e.support.promqlMetricNames
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DashboardE2ETest : KachiObservabilityE2ETestBase() {
    private lateinit var identifiers: List<String>

    @BeforeAll
    fun deliverUnderObservation() {
        awaitScrapeOfEveryService()
        identifiers = deliverOneNotification() + manageKeywordInBrowser()
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.missingMetrics(http, listOf(ARRIVAL)) })
        awaitScrapeOfEveryService()
    }

    @Test
    @DisplayName("저장소의 화면 파일이 모두 Grafana에 올라간다")
    fun provisionEveryDashboard() {
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.dashboardFileUids(http) - observability.dashboardUids(http) })
    }

    @Test
    @DisplayName("알림이 도착한 뒤 모든 화면의 조회식이 오류 없이 값을 낸다")
    fun answerEveryDashboardQuery() {
        val queries = observability.dashboardQueries(http)
        assertEquals(emptySet(), EMPTY_IN_NORMAL_FLOW + ZERO_IN_NORMAL_FLOW - queries.map { it.panel }.toSet(), "화면에 없는 패널")

        // increase가 세는 둘째 증가(처음 생긴 시계열의 첫 증가는 세지 못함)
        deliverOneNotification()
        manageKeywordInBrowser()

        // 한 번이라도 값을 낸 패널(짧은 구간을 세는 패널은 알림이 지나간 뒤 다시 비거나 0이 됨)
        val answered = mutableSetOf<DashboardQuery>()
        val counted = mutableSetOf<String>()
        val silent = awaitUntilNone(METRICS_TIMEOUT) {
            queries.forEach { query ->
                val values = observability.values(http, query)
                if (values.isNotEmpty()) answered += query
                if (values.any { it > 0 }) counted += query.panel
            }
            val empty = queries.filter { it !in answered && it.panel !in EMPTY_IN_NORMAL_FLOW }.map { "값 없음: $it" }
            val zero = queries.map { it.panel }.toSet() - counted - EMPTY_IN_NORMAL_FLOW - ZERO_IN_NORMAL_FLOW
            empty + zero.map { "모두 0: $it" }
        }

        assertEquals(emptyList(), silent)
    }

    @Test
    @DisplayName("지표의 tag에 사용자, 주소, token, 알림, 키워드 구독의 식별자가 없다")
    fun hideIdentifiersFromLabels() {
        val labels = observability.labelValues(http)

        assertEquals(emptyList(), identifiers.filter { identifier -> labels.any { identifier in it } })
    }

    @Test
    @DisplayName("장애 알람 규칙이 모두 오류 없이 평가된다")
    fun evaluateEveryAlertRule() {
        assertEquals(emptyList(), awaitUntilNone(EVALUATION_TIMEOUT) { observability.alertRules(http).filterNot { it.evaluated } })

        val rules = observability.alertRules(http)
        assertTrue(rules.isNotEmpty(), "파일에서 만든 규칙이 있어야 한다")
        assertEquals(emptyList(), rules.filter { it.health != "ok" })
    }

    @Test
    @DisplayName("소비자가 모두 접속해 있으면 소비자 없음과 Kafka 응답 없음의 식이 아무것도 내지 않는다")
    fun findEveryConsumer() {
        val rules = listOf("kachi-consumer-absent", "kachi-kafka-unreadable")

        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { rules.flatMap { observability.alertRuleResult(http, it) } })
    }

    @Test
    @DisplayName("story-service와 ai-service가 읽을 수 없는 메시지를 받으면 메시지 처리 포기의 식이 DLT topic마다 0보다 큰 값을 낸다")
    fun countDeadLetters() {
        listOf(KafkaSupport.TOPIC_NEWS_COLLECTED, KafkaSupport.TOPIC_STORY_ARTICLE_ATTACHED).forEach { topic ->
            kafka.send(topic, key = KafkaSupport.UNREADABLE, value = KafkaSupport.UNREADABLE)
        }

        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { listOf("story.assembly.dlt", "ai.story.dlt") - alertedDltTopics() })
    }

    @Test
    @DisplayName("exporter가 MySQL, MongoDB, Redis에 모두 접속한다")
    fun reachEveryStore() {
        val stores = listOf("MySQL", "MongoDB", "Redis")

        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) {
            stores - observability.alertRuleResult(http, "kachi-store-unreachable")
                .filter { it.path("value").path(1).asString() == "1" }
                .map { it.path("metric").path("store").asString() }.toSet()
        })
    }

    @Test
    @DisplayName("화면과 장애 알람의 식이 쓰는 프레임워크 지표를 서비스와 인프라가 낸다")
    fun exposeFrameworkMetrics() {
        val expressions = observability.dashboardQueries(http).map { it.expression } + observability.alertRuleExpressions(http)
        val names = expressions.flatMap(::promqlMetricNames).distinct()
            .filterNot { it.startsWith(KACHI_METRIC_PREFIX) || it.startsWith(INFERENCE_SERVER_METRIC_PREFIX) }
        assertTrue("up" in names, "식에서 읽은 이름: $names")

        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.missingMetrics(http, names) })
    }

    private fun alertedDltTopics(): Set<String> {
        return observability.alertRuleResult(http, "kachi-message-dlt")
            .filter { it.path("value").path(1).asString().toDouble() > 0 }
            .map { it.path("metric").path("topic").asString() }
            .toSet()
    }

    private fun awaitScrapeOfEveryService() {
        val now = observability.currentSeconds(http)
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.servicesNotScrapedSince(http, now) })
    }

    /** 알림 하나를 보내고, 지표에 실리면 안 되는 값을 돌려주는 함수. */
    private fun deliverOneNotification(): List<String> {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Dashboard")
        val user = users.registerUser("dashboard")
        val webhookPath = UUID.randomUUID().toString()
        users.bindSlack(user, webhookPath)
        users.subscribe(user, keyword.displayName, setOf(SLACK))
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        val requestId = summaryRequestId(awaitSummaryOf(storyId), user.userId, SLACK)
        notifications.awaitStatus(requestId, NotificationStore.STATUS_SENT)
        val notificationId = notifications.findByRecipient(user.userId, requestId).single()["_id"].toString()
        return listOf(user.userId, user.accessToken, webhookPath, storyId, requestId, notificationId)
    }

    /** 로그인한 브라우저로 키워드를 등록하고 지운 뒤, 지표에 실리면 안 되는 값을 돌려주는 함수. */
    private fun manageKeywordInBrowser(): List<String> {
        val id = UUID.randomUUID().toString()
        val account = TestGoogleAccount(id = id, email = "browser-$id@kachi.e2e", name = "브라우저 사용자").also { cluster.googleOAuth.addAccount(it) }
        val browser = WebBrowser(cluster.gateway.baseUrl, http).also { it.loginWithGoogle(account) }
        val userId = browser.get("/api/v1/me").expect(200).data.path("id").asString()
        browser.write("PUT", "/api/v1/me/channel-bindings/SLACK", mapOf("webhookUrl" to "${UserServiceClient.SLACK_WEBHOOK_PREFIX}$id")).expect(200, 201)
        val keyword = mapOf("name" to TestKeyword.unique("Browser").displayName, "channels" to setOf(SLACK))
        val subscriptionId = browser.write("POST", "/api/v1/me/keywords", keyword).expect(201).data.path("id").asString()
        browser.write("DELETE", "/api/v1/me/keywords/$subscriptionId").expect(200, 204)
        return listOf(id, account.email, userId, subscriptionId)
    }

    private companion object {
        /** 알림이 도착해야 생기는 지표. */
        const val ARRIVAL = "kachi_notification_request_to_arrival_delay_seconds_count"

        const val KACHI_METRIC_PREFIX = "kachi_"

        /** TEI의 지표(추론 서버 stub은 지표를 내지 않음). */
        const val INFERENCE_SERVER_METRIC_PREFIX = "te_"

        /** 정상 흐름에서 값이 없는 패널(실패의 원인, 분리의 응답, 지표를 내지 않는 추론 서버 stub, 하루에 한 번 도는 작업). */
        val EMPTY_IN_NORMAL_FLOW = panels("Kachi 수집", "provider 호출 실패") +
            panels("Kachi story", "추론 호출 실패", "TEI 대기열", "TEI 처리 시간 p95") +
            panels("Kachi 요약", "호출 실패의 원인", "막힌 모델", "분리 요청에 온 응답") +
            panels("Kachi 알림", "채널 호출 실패의 원인") +
            panels("Kachi 플랫폼", "메시지 처리 실패", "DLT에 쌓인 메시지", "MongoDB 명령 실패", "드물게 도는 작업")

        /** 정상 흐름에서 0인 패널(실패, 대기, 테스트가 일으키지 않는 작업, 5분에서 10분마다 도는 작업). */
        val ZERO_IN_NORMAL_FLOW = panels(
            "Kachi 전체 흐름",
            "밀린 수집 이벤트", "밀린 story 이벤트", "밀린 요약 이벤트", "밀린 알림 요청", "밀린 발송 메시지",
            "발행하지 못한 이벤트가 기다린 시간", "운영자가 복구해야 하는 건수", "외부 호출과 라우팅의 실패 비율"
        ) + panels(
            "Kachi 수집",
            "기사를 버린 수집의 비율", "버린 item", "발행하지 못한 이벤트가 기다린 시간", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi story",
            "열린 서킷", "서킷", "병합한 쌍과 닫은 story", "병합과 닫기의 실행 결과", "소비하지 못하고 남은 메시지", "처리를 포기한 메시지",
            "발행하지 못한 이벤트가 기다린 시간", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 요약",
            "요약을 기다린 시간", "요약할 시각이 지난 시간", "격리된 story", "가장 오래 격리된 시간", "분리 응답을 기다리는 기사",
            "분리 응답을 가장 오래 기다린 시간", "제외하고 되돌린 기사", "확인하지 않은 제외 기사", "제외를 가장 오래 확인하지 않은 시간",
            "token을 보고하지 않은 응답", "소비하지 못하고 남은 메시지", "처리를 포기한 메시지",
            "발행하지 못한 이벤트가 기다린 시간", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 알림",
            "채널 호출 실패 비율", "보내지 못한 알림", "DEAD로 끝난 알림", "라우팅을 포기한 이벤트", "처리하지 못해 보관한 발송 메시지", "멈춘 발송의 회수",
            "가장 오래 멈춘 시간", "끝나지 않은 알림", "상태마다 가장 오래 머문 시간", "소비하지 못하고 남은 메시지",
            "발행하지 못한 이벤트가 기다린 시간", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 플랫폼",
            "남은 메시지", "topic마다 남은 메시지", "최근 10분의 오류 로그", "경고와 오류 로그", "DB 연결 대기", "user-service 5xx 비율",
            "5분에서 10분마다 도는 작업", "MySQL 느린 쿼리와 row lock 대기", "MongoDB에서 기다리는 읽기와 쓰기"
        )

        // 규칙의 평가 주기 1분의 두 배와 여유
        val EVALUATION_TIMEOUT: Duration = Duration.ofSeconds(150)

        fun panels(dashboard: String, vararg titles: String): Set<String> = titles.map { "$dashboard / $it" }.toSet()
    }
}

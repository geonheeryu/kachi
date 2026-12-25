package me.rgunny.kachi.e2e

import me.rgunny.kachi.e2e.support.DashboardQuery
import me.rgunny.kachi.e2e.support.KachiObservability
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestKeyword
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Grafana의 화면과 장애 알람이 지표를 읽는지 확인하는 테스트.
 */
class DashboardE2ETest : KachiCycleE2ETestBase() {
    private lateinit var observability: KachiObservability
    private lateinit var delivered: List<String>

    @BeforeAll
    fun deliverUnderObservation() {
        observability = KachiObservability(cluster.infrastructure.network, cluster.services())
        observability.start()

        val services = cluster.services().map { it.module }
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { services - observability.scrapedServices(http) })
        delivered = deliverOneNotification()
        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.missingMetrics(http, listOf(ARRIVAL)) })
    }

    @AfterAll
    fun stopObservability() {
        if (::observability.isInitialized) observability.close()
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

        // 처음 생긴 시계열의 첫 증가는 increase가 세지 못해, 시계열이 모두 생긴 뒤에 알림을 하나 더 보낸다.
        deliverOneNotification()

        // 짧은 구간을 세는 패널은 알림이 지나간 뒤 다시 비거나 0이 된다. 한 번이라도 값을 냈으면 통과다.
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
    @DisplayName("지표의 tag에 알림을 받은 사용자, 주소, token, 알림의 식별자가 없다")
    fun hideIdentifiersFromLabels() {
        // 서비스마다 수집 시각이 달라, 알림이 지나간 뒤의 값이 모두 수집될 때까지 기다림
        Thread.sleep(POLL_INTERVAL.multipliedBy(2).toMillis())

        val labels = observability.labelValues(http)

        assertEquals(emptyList(), delivered.filter { secret -> labels.any { secret in it } })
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
    @DisplayName("장애 알람 규칙이 쓰는 프레임워크 지표를 서비스가 낸다")
    fun exposeFrameworkMetricsOfAlertRules() {
        val names = observability.alertRuleMetrics(http).filterNot { it.startsWith("kachi_") }
        assertTrue("up" in names, "규칙의 식에서 읽은 이름: $names")

        assertEquals(emptyList(), awaitUntilNone(METRICS_TIMEOUT) { observability.missingMetrics(http, names) })
    }

    /** 알림 하나를 보내고, 지표에 실리면 안 되는 값을 돌려주는 함수. */
    private fun deliverOneNotification(): List<String> {
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Dashboard")
        val user = users.registerUser("dashboard")
        val webhookPath = UUID.randomUUID().toString()
        users.bindSlack(user, webhookPath)
        users.subscribe(user, keyword.displayName, setOf(SLACK))
        cluster.llm.respondSummary(marker)
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        val requestId = summaryRequestId(readSummary(awaitSummaryRecordOf(storyId)), user.userId, SLACK)
        notifications.awaitStatus(requestId, NotificationStore.STATUS_SENT)
        val notificationId = notifications.findByRecipient(user.userId, requestId).single()["_id"].toString()
        return listOf(user.userId, user.accessToken, webhookPath, storyId, requestId, notificationId)
    }

    private fun <T> awaitUntilNone(timeout: Duration, remaining: () -> List<T>): List<T> {
        val deadline = Instant.now().plus(timeout)
        while (true) {
            val left = remaining()
            if (left.isEmpty() || Instant.now().isAfter(deadline)) return left
            Thread.sleep(POLL_INTERVAL.toMillis())
        }
    }

    private companion object {
        /** 알림이 도착해야 생기는 지표. */
        const val ARRIVAL = "kachi_notification_request_to_arrival_delay_seconds_count"

        /** 정상 흐름에서 값이 없는 패널(실패의 까닭, 지표를 내지 않는 추론 서버 stub, 하루에 한 번 도는 작업). */
        val EMPTY_IN_NORMAL_FLOW = panels("Kachi 수집", "provider 호출 실패") +
            panels("Kachi story", "추론 호출 실패", "TEI 대기열", "TEI 처리 시간 p95") +
            panels("Kachi 요약", "요약하지 않은 까닭", "호출 실패의 까닭", "막힌 모델") +
            panels("Kachi 알림", "채널 호출 실패의 까닭") +
            panels("Kachi 플랫폼", "메시지 처리 실패", "MongoDB 명령 실패", "드물게 도는 작업")

        /** 정상 흐름에서 0인 패널(실패, 밀림과 대기, 테스트가 일으키지 않는 작업). */
        val ZERO_IN_NORMAL_FLOW = panels(
            "Kachi 전체 흐름",
            "밀린 수집 이벤트", "밀린 story 이벤트", "밀린 요약 이벤트", "밀린 알림 요청", "밀린 발송 메시지",
            "발행하지 못한 이벤트의 나이", "사람이 풀어야 하는 일", "외부 호출과 라우팅의 실패 비율"
        ) + panels(
            "Kachi 수집",
            "기사를 버린 수집의 비율", "버린 item", "발행하지 못한 이벤트의 나이", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi story",
            "열린 서킷", "서킷", "병합한 쌍과 닫은 story", "소비하지 못하고 남은 메시지",
            "발행하지 못한 이벤트의 나이", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 요약",
            "요약을 기다린 시간", "격리된 story", "가장 오래된 격리의 나이", "token을 보고하지 않은 응답", "소비하지 못하고 남은 메시지",
            "발행하지 못한 이벤트의 나이", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 알림",
            "채널 호출 실패 비율", "보내지 못한 알림", "DEAD로 끝난 알림", "라우팅을 포기한 이벤트", "처리하지 못해 보관한 발송 메시지", "멈춘 발송의 회수",
            "가장 오래 멈춘 시간", "끝나지 않은 알림", "상태마다 가장 오래 머문 시간", "소비하지 못하고 남은 메시지",
            "발행하지 못한 이벤트의 나이", "발행 포기", "발행을 포기한 이벤트"
        ) + panels(
            "Kachi 플랫폼",
            "남은 메시지", "topic마다 남은 메시지", "최근 10분의 오류 로그", "경고와 오류 로그", "DB 연결 대기", "user-service 5xx 비율",
            "5분에서 10분마다 도는 작업"
        )

        // Kafka consumer는 뜨고 1분쯤 지나야 남은 메시지의 수를 낸다.
        val METRICS_TIMEOUT: Duration = Duration.ofMinutes(3)

        // 규칙의 평가 주기 1분의 두 배와 여유
        val EVALUATION_TIMEOUT: Duration = Duration.ofSeconds(150)
        val POLL_INTERVAL: Duration = Duration.ofSeconds(5)

        fun panels(dashboard: String, vararg titles: String): Set<String> = titles.map { "$dashboard / $it" }.toSet()
    }
}

package me.rgunny.kachi.e2e

import me.rgunny.kachi.ai.contract.AiSummaryCreatedEvent
import me.rgunny.kachi.e2e.support.JsonHttp
import me.rgunny.kachi.e2e.support.KachiCluster
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.PrometheusMetrics
import me.rgunny.kachi.e2e.support.ServiceLogsOnFailure
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestKeyword
import me.rgunny.kachi.e2e.support.TestNewsArticle
import me.rgunny.kachi.e2e.support.UserServiceClient
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * e2e 시나리오 클래스의 공통 뼈대.
 *
 * 모든 클래스가 [KachiCluster.shared] 하나를 쓴다.
 * 테스트 메서드는 서로 순서에 기대지 않는다. 각자 고유한 사용자·키워드·[StoryMarker]를 만들고 storyId와 requestId로 자기 결과만 찾는다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(ServiceLogsOnFailure::class)
abstract class KachiCycleE2ETestBase {
    protected val http = JsonHttp()
    protected lateinit var cluster: KachiCluster
    protected lateinit var users: UserServiceClient
    protected lateinit var kafka: KafkaSupport
    protected lateinit var notifications: NotificationStore
    protected lateinit var workerMetrics: PrometheusMetrics

    @BeforeAll
    fun connectCluster() {
        cluster = KachiCluster.shared()
        users = UserServiceClient(cluster.userService.baseUrl, http, cluster.googleOAuth, cluster.serviceTokens)
        kafka = KafkaSupport(cluster.infrastructure.kafka.bootstrapServers)
        notifications = NotificationStore(
            cluster.infrastructure.mongoUriFromHost(KachiCluster.NOTIFICATION_DATABASE),
            KachiCluster.NOTIFICATION_DATABASE
        )
        workerMetrics = PrometheusMetrics(http, cluster.worker.baseUrl)
    }

    @AfterAll
    fun closeClients() {
        if (::notifications.isInitialized) notifications.close()
    }

    /**
     * [marker] story의 기사 [count]건을 Google News stub의 [keywords] 검색 결과마다 둔다.
     *
     * 키워드가 여럿이면 같은 기사(같은 URL)가 각 검색에 나오고, collector는 그 기사의 matchedKeywords를 합친다.
     * [event]는 제목과 URL에 쓰는 사건 이름이고 [marker]로 시작한다. 한 story에 기사를 더 붙일 때 앞의 기사와 다른 이름을 준다.
     */
    protected fun publishArticles(
        marker: StoryMarker,
        keywords: List<TestKeyword>,
        count: Int,
        event: String = marker.value
    ): List<TestNewsArticle> {
        val now = Instant.now()
        val articles = List(count) { index ->
            TestNewsArticle(
                title = "$event e2e 기사 ${index + 1}",
                url = "https://news.example.com/$event/${index + 1}",
                publisher = "e2e-press",
                publishedAt = now.minus(Duration.ofMinutes(count - index.toLong()))
            )
        }
        keywords.forEach { cluster.news.publish(it.canonicalKey, articles) }
        return articles
    }

    /**
     * collector-service 수집 API로 활성 키워드 전체를 Google에서 한 번 수집한다.
     *
     * 수집은 동기라 돌아오면 기사와 outbox 행이 저장돼 있다. 새로 저장된 기사 수를 돌려준다.
     */
    protected fun collectNews(): Int {
        val response = http.post(
            "${cluster.collector.baseUrl}/api/v1/admin/collections/news",
            mapOf("sources" to listOf("GOOGLE")),
            bearer = users.loginAdmin(cluster.adminPassword)
        ).expect(200)
        return response.data.path("collectedCount").asInt()
    }

    /** `story.article.attached`에서 [keyword]가 붙은 기사 [articleCount]건을 기다려 그 storyId를 돌려주는 함수. */
    protected fun awaitStoryOf(keyword: TestKeyword, articleCount: Int): String {
        val events = kafka.recordsOf(KafkaSupport.TOPIC_STORY_ARTICLE_ATTACHED, expected = articleCount, timeout = PIPELINE_TIMEOUT) {
            it.value() != KafkaSupport.UNREADABLE && keyword.canonicalKey in readAttached(it).storyKeywords
        }.map(::readAttached)
        assertEquals(articleCount, events.size, "story.article.attached for ${keyword.canonicalKey}")
        val storyIds = events.map { it.storyId }.toSet()
        assertEquals(1, storyIds.size, "기사가 story 하나에 붙어야 한다: $storyIds")
        return storyIds.single()
    }

    /** [storyId]의 [version]번째 요약 버전이 실린 `ai.summary.created` 레코드를 기다리는 함수. */
    protected fun awaitSummaryRecordOf(storyId: String, version: Long = 1): ConsumerRecord<String, String> {
        val records = kafka.recordsOf(KafkaSupport.TOPIC_SUMMARY_CREATED, expected = 1, timeout = PIPELINE_TIMEOUT) {
            it.key() == storyId && readSummary(it).version == version
        }
        assertEquals(1, records.size, "ai.summary.created for story $storyId version $version")
        return records.single()
    }

    protected fun awaitSummaryOf(storyId: String, version: Long = 1): AiSummaryCreatedEvent {
        return readSummary(awaitSummaryRecordOf(storyId, version))
    }

    /** [topic]에서 key가 [storyId]인 레코드 하나를 기다리는 함수. */
    protected fun awaitRecordOf(topic: String, storyId: String): ConsumerRecord<String, String> {
        val records = kafka.recordsOf(topic, expected = 1, timeout = PIPELINE_TIMEOUT) { it.key() == storyId }
        assertEquals(1, records.size, "$topic for story $storyId")
        return records.single()
    }

    /** 모든 관리자에게 [eventKey]의 알림이 바인딩한 채널마다 한 통씩만 갔는지 확인하는 함수. */
    protected fun assertDeliveredToEveryAdmin(eventKey: String) {
        val admins = users.admins()
        assertTrue(admins.isNotEmpty(), "관리자가 있어야 한다")
        admins.forEach { (adminId, channels) ->
            val sent = notifications.awaitSentChannels(adminId, requestIdPrefix = "$eventKey:u:$adminId:c:", expectedCount = channels.size)
            assertEquals(channels.toSet(), sent, "admin $adminId")
        }
        assertEquals(admins.values.sumOf { it.size }.toLong(), notifications.countByRequestIdPrefix("$eventKey:"))
    }

    protected fun summaryRequestId(summary: AiSummaryCreatedEvent, userId: String, channel: String): String {
        return "sum:${summary.storyId}:${summary.version}:u:$userId:c:$channel"
    }

    protected fun readSummary(record: ConsumerRecord<String, String>): AiSummaryCreatedEvent {
        return http.jsonMapper.readValue(record.value(), AiSummaryCreatedEvent::class.java)
    }

    private fun readAttached(record: ConsumerRecord<String, String>): StoryArticleAttachedEvent {
        return http.jsonMapper.readValue(record.value(), StoryArticleAttachedEvent::class.java)
    }

    protected companion object {
        const val SLACK = "SLACK"
        const val DISCORD = "DISCORD"
        const val TELEGRAM = "TELEGRAM"

        // ai-service `kachi.ai.story-summary.min-new-articles` 기본값(덮어쓰지 않음)
        const val MIN_NEW_ARTICLES = 3

        // 수집에서 요약 이벤트까지(첫 테스트의 consumer group 합류 포함)
        val PIPELINE_TIMEOUT: Duration = Duration.ofSeconds(120)
    }
}

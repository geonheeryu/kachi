package me.rgunny.kachi.collector

import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.inbound.collection.NewsCollectionExecutor
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.convention.TestBean
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.assertEquals

@ActiveProfiles("test")
@SpringBootTest
@Import(CollectorServiceTestContainersConfig::class)
@DisplayName("수집 지표의 배선")
class NewsCollectionMetricsIntegrationTest {

    @TestBean(name = "googleNewsWebClient", methodName = "stubGoogleNewsWebClient")
    private lateinit var googleNewsWebClient: WebClient

    @TestBean(methodName = "fixedClock")
    private lateinit var clock: Clock

    @Autowired
    private lateinit var executor: NewsCollectionExecutor

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Test
    @DisplayName("test 프로파일에서 켜진 provider의 시리즈만 등록한다")
    fun registerSeriesOnlyForEnabledProviders() {
        listOf(
            CollectorMetricContract.ARTICLES,
            CollectorMetricContract.PROVIDER_CALL,
            CollectorMetricContract.PROVIDER_ITEMS_DROPPED
        ).forEach { name ->
            assertEquals(
                setOf("GOOGLE"),
                meterRegistry.get(name).meters()
                    .map { it.id.getTag(CollectorMetricContract.TAG_PROVIDER) }
                    .toSet(),
                name
            )
        }
    }

    @Test
    @DisplayName("수집 한 번이 실행, 기사 수, provider 호출, 버린 item 지표에 기록된다")
    fun recordOneCollection(): Unit = runBlocking {
        executor.execute(CollectNewsCommand(keywords = listOf(CollectedKeyword.of("NVIDIA"))))

        assertCounter(1.0, CollectorMetricContract.RUN, "result", "succeeded")
        assertTimerCount(1, CollectorMetricContract.RUN_DURATION, "result", "succeeded")
        assertCounter(2.0, CollectorMetricContract.ARTICLES, "provider", "GOOGLE", "result", "fetched")
        assertCounter(1.0, CollectorMetricContract.ARTICLES, "provider", "GOOGLE", "result", "saved")
        assertCounter(0.0, CollectorMetricContract.ARTICLES, "provider", "GOOGLE", "result", "duplicated")
        assertCounter(1.0, CollectorMetricContract.ARTICLES, "provider", "GOOGLE", "result", "expired")
        assertCounter(1.0, CollectorMetricContract.PROVIDER_CALL, "provider", "GOOGLE", "result", "success")
        assertTimerCount(1, CollectorMetricContract.PROVIDER_CALL_DURATION, "provider", "GOOGLE", "result", "success")
        assertCounter(1.0, CollectorMetricContract.PROVIDER_ITEMS_DROPPED, "provider", "GOOGLE", "reason", "incomplete")
    }

    private fun assertCounter(expected: Double, name: String, vararg tags: String) {
        assertEquals(expected, meterRegistry.get(name).tags(*tags).counter().count(), "$name ${tags.toList()}")
    }

    private fun assertTimerCount(expected: Long, name: String, vararg tags: String) {
        assertEquals(expected, meterRegistry.get(name).tags(*tags).timer().count(), "$name ${tags.toList()}")
    }

    private companion object {
        // 저장할 기사, 발행 48시간을 넘긴 기사, 제목이 없는 item
        val RSS_BODY = """
            <rss>
              <channel>
                <item>
                  <title>NVIDIA 실적 발표</title>
                  <link>https://kachi.com/news/metrics-wiring-1</link>
                  <description>엔비디아가 2분기 실적을 발표했다</description>
                  <pubDate>${pubDate(hoursAgo = 14)}</pubDate>
                </item>
                <item>
                  <title>NVIDIA 신제품 공개</title>
                  <link>https://kachi.com/news/metrics-wiring-3</link>
                  <description>엔비디아가 새 GPU를 공개했다</description>
                  <pubDate>${pubDate(hoursAgo = 49)}</pubDate>
                </item>
                <item>
                  <link>https://kachi.com/news/metrics-wiring-2</link>
                  <description>제목 없음</description>
                  <pubDate>${pubDate(hoursAgo = 14)}</pubDate>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        private fun pubDate(hoursAgo: Long): String {
            val publishedAt = CollectorTestFixture.NOW.minus(Duration.ofHours(hoursAgo))
            return DateTimeFormatter.RFC_1123_DATE_TIME.format(publishedAt.atOffset(ZoneOffset.UTC))
        }

        @JvmStatic
        fun fixedClock(): Clock = CollectorTestFixture.CLOCK

        @JvmStatic
        fun stubGoogleNewsWebClient(): WebClient {
            return WebClient.builder()
                .exchangeFunction { Mono.just(ClientResponse.create(HttpStatus.OK).body(RSS_BODY).build()) }
                .build()
        }
    }
}

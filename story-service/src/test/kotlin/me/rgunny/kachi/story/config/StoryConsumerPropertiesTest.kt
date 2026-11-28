package me.rgunny.kachi.story.config

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.core.io.ClassPathResource

/** 항목 검증과 운영 yaml 바인딩을 보는 테스트. */
@DisplayName("StoryConsumerProperties")
class StoryConsumerPropertiesTest {

    @Test
    @DisplayName("group-id·auto-offset-reset·topic·dlt topic은 비어 있을 수 없다")
    fun rejectBlankNames() {
        assertFailsWith<IllegalArgumentException> { properties(groupId = " ") }
        assertFailsWith<IllegalArgumentException> { properties(autoOffsetReset = "") }
        assertFailsWith<IllegalArgumentException> { StoryConsumerProperties.Topics(newsCollected = " ") }
        assertFailsWith<IllegalArgumentException> { StoryConsumerProperties.Dlt(topic = "") }
    }

    @Test
    @DisplayName("split-request의 group-id·topic·dlt topic은 비어 있을 수 없다")
    fun rejectBlankSplitRequestNames() {
        assertFailsWith<IllegalArgumentException> { splitRequest(groupId = " ") }
        assertFailsWith<IllegalArgumentException> { splitRequest(groupId = "") }
        assertFailsWith<IllegalArgumentException> { splitRequest(topic = " ") }
        assertFailsWith<IllegalArgumentException> { splitRequest(dltTopic = "") }
    }

    @Test
    @DisplayName("split-request의 group-id가 없는 설정은 바인딩되지 않는다")
    fun rejectMissingSplitRequestGroupId() {
        val source = MapConfigurationPropertySource(productionYaml().filterKeys { it != "kachi.story.consumer.split-request.group-id" })

        assertFailsWith<BindException> {
            Binder(source).bind(StoryConsumerProperties.PREFIX, StoryConsumerProperties::class.java).get()
        }
    }

    @Test
    @DisplayName("concurrency와 max-poll-records는 1 이상이어야 한다")
    fun rejectNonPositiveConcurrencyAndPollRecords() {
        assertFailsWith<IllegalArgumentException> { properties(concurrency = 0) }
        assertFailsWith<IllegalArgumentException> { properties(maxPollRecords = 0) }
    }

    @Test
    @DisplayName("retry는 initial-backoff 양수, max-backoff는 그 이상, multiplier는 1 이상이어야 한다")
    fun validateRetry() {
        assertFailsWith<IllegalArgumentException> { retry(initialBackoff = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { retry(initialBackoff = Duration.ofSeconds(2), maxBackoff = Duration.ofSeconds(1)) }
        assertFailsWith<IllegalArgumentException> { retry(multiplier = 0.9) }
        assertEquals(Duration.ofSeconds(1), retry(initialBackoff = Duration.ofSeconds(1), maxBackoff = Duration.ofSeconds(1)).maxBackoff)
    }

    @Test
    @DisplayName("운영 application.yaml의 kachi.story.consumer 값이 그대로 바인딩된다")
    fun bindProductionYaml() {
        val source = MapConfigurationPropertySource(productionYaml())

        val properties = Binder(source).bind(StoryConsumerProperties.PREFIX, StoryConsumerProperties::class.java).get()

        assertEquals("story-service", properties.groupId)
        assertEquals("earliest", properties.autoOffsetReset)
        assertEquals(1, properties.concurrency)
        assertEquals(10, properties.maxPollRecords)
        assertEquals("collector.news.collected", properties.topics.newsCollected)
        assertEquals("story.assembly.dlt", properties.dlt.topic)
        assertEquals(Duration.ofSeconds(1), properties.retry.initialBackoff)
        assertEquals(Duration.ofSeconds(30), properties.retry.maxBackoff)
        assertEquals(2.0, properties.retry.multiplier)
        assertEquals(false, properties.splitRequest.enabled)
        assertEquals("story-service-split-request", properties.splitRequest.groupId)
        assertEquals("ai.story.split-requested", properties.splitRequest.topic)
        assertEquals("story.split-request.dlt", properties.splitRequest.dlt.topic)
    }

    private fun properties(
        groupId: String = "story-service",
        autoOffsetReset: String = "earliest",
        concurrency: Int = 1,
        maxPollRecords: Int = 10
    ): StoryConsumerProperties {
        return StoryConsumerProperties(
            groupId = groupId,
            autoOffsetReset = autoOffsetReset,
            concurrency = concurrency,
            maxPollRecords = maxPollRecords,
            topics = StoryConsumerProperties.Topics(newsCollected = "collector.news.collected"),
            dlt = StoryConsumerProperties.Dlt(topic = "story.assembly.dlt"),
            retry = retry(),
            splitRequest = StoryConsumerProperties.SplitRequest(
                enabled = false,
                groupId = "story-service-split-request",
                topic = "ai.story.split-requested",
                dlt = StoryConsumerProperties.Dlt(topic = "story.split-request.dlt")
            )
        )
    }

    private fun splitRequest(
        groupId: String = "story-service-split-request",
        topic: String = "ai.story.split-requested",
        dltTopic: String = "story.split-request.dlt"
    ): StoryConsumerProperties.SplitRequest {
        return StoryConsumerProperties.SplitRequest(
            enabled = false,
            groupId = groupId,
            topic = topic,
            dlt = StoryConsumerProperties.Dlt(topic = dltTopic)
        )
    }

    private fun productionYaml(): Map<String, String> {
        val factory = YamlPropertiesFactoryBean()
        factory.setResources(ClassPathResource("application.yaml"))
        val yaml = requireNotNull(factory.getObject()) { "application.yaml을 읽지 못했습니다" }

        return yaml.entries.associate { (key, value) -> key.toString() to value.toString() }
    }

    private fun retry(
        initialBackoff: Duration = Duration.ofSeconds(1),
        maxBackoff: Duration = Duration.ofSeconds(30),
        multiplier: Double = 2.0
    ): StoryConsumerProperties.Retry {
        return StoryConsumerProperties.Retry(initialBackoff = initialBackoff, maxBackoff = maxBackoff, multiplier = multiplier)
    }
}

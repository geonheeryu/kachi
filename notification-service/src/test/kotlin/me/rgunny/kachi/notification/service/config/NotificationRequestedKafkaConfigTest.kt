package me.rgunny.kachi.notification.service.config

import java.time.Duration
import kotlin.test.assertEquals
import me.rgunny.kachi.notification.exception.NotificationRequestInProgressException
import me.rgunny.kachi.notification.service.adapter.inbound.messaging.InvalidNotificationRequestedMessageException
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.clients.producer.MockProducer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.core.ProducerFactory
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.KafkaMessageListenerContainer
import org.springframework.kafka.listener.ListenerExecutionFailedException

@DisplayName("NotificationRequestedKafkaConfig")
class NotificationRequestedKafkaConfigTest {
    private val producer = MockProducer(true, null, StringSerializer(), StringSerializer())
    private val handler = NotificationRequestedKafkaConfig().notificationRequestedErrorHandler(
        kafkaTemplate = KafkaTemplate(ProducerFactory { producer }),
        properties = properties(),
    )

    @Test
    @DisplayName("일시 장애는 retry 설정의 횟수만큼 처리한 뒤 DLT로 보낸다")
    fun retryTransientFailure() {
        assertEquals(3, attemptsUntilDlt(IllegalStateException("db-down")))
    }

    @Test
    @DisplayName("앞선 접수가 끝나지 않은 요청은 in-progress-retry 설정의 횟수만큼 처리한 뒤 DLT로 보낸다")
    fun retryInProgressRequestLonger() {
        assertEquals(7, attemptsUntilDlt(NotificationRequestInProgressException("request-1")))
    }

    @Test
    @DisplayName("읽을 수 없는 요청은 재시도 없이 DLT로 보낸다")
    fun sendInvalidMessageToDlt() {
        assertEquals(1, attemptsUntilDlt(InvalidNotificationRequestedMessageException("invalid payload")))
    }

    private fun attemptsUntilDlt(cause: Exception): Int {
        val record = ConsumerRecord<String, String>(TOPIC, 0, 1L, "key", "{}")
        val container = KafkaMessageListenerContainer(
            DefaultKafkaConsumerFactory<String, String>(emptyMap<String, Any>()),
            ContainerProperties(TOPIC),
        )
        val consumer = MockConsumer<String, String>("earliest")
        var attempts = 1
        while (!handler.handleOne(ListenerExecutionFailedException("listener failed", cause), record, consumer, container)) {
            attempts++
        }

        assertEquals(DLT_TOPIC, producer.history().single().topic())
        return attempts
    }

    private fun properties(): NotificationServiceProperties {
        return NotificationServiceProperties(
            request = NotificationServiceProperties.Request(
                topic = TOPIC,
                groupId = "notification-service",
                autoOffsetReset = "earliest",
                dedupeTtl = Duration.ofHours(24),
                dlt = NotificationServiceProperties.Request.Dlt(DLT_TOPIC),
                retry = NotificationServiceProperties.Request.Retry(maxAttempts = 3, backoff = Duration.ZERO),
                inProgressRetry = NotificationServiceProperties.Request.Retry(maxAttempts = 7, backoff = Duration.ZERO),
            ),
            dispatch = NotificationServiceProperties.Dispatch("notification.dispatch"),
            outbox = NotificationServiceProperties.Outbox(
                publisherId = "publisher-1",
                batchSize = 1,
                pollInterval = Duration.ofSeconds(1),
                publishingVisibilityTimeout = Duration.ofSeconds(30),
                retry = NotificationServiceProperties.Outbox.Retry(
                    maxAttempts = 3,
                    baseDelay = Duration.ofSeconds(1),
                    maxDelay = Duration.ofMinutes(1),
                ),
                scheduler = NotificationServiceProperties.Outbox.Scheduler(enabled = false),
            ),
            resend = NotificationServiceProperties.Resend(publishInterval = Duration.ofSeconds(2)),
        )
    }

    private companion object {
        const val TOPIC = "notification.requested"
        const val DLT_TOPIC = "notification.requested.dlt"
    }
}

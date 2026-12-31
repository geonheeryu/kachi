package me.rgunny.kachi.notification.routing.config

import java.time.Clock
import me.rgunny.kachi.notification.routing.adapter.inbound.messaging.InvalidAiEventMessageException
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import me.rgunny.kachi.notification.routing.adapter.monitoring.RetryingRecordTracker
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.core.KafkaOperations
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.RetryListener
import org.springframework.util.backoff.ExponentialBackOff

/**
 * ai.* topic을 읽는 routing listener 전용 Kafka runtime 설정.
 */
@Configuration
class NotificationRoutingKafkaConfig {

    @Bean
    fun notificationRoutingKafkaListenerContainerFactory(
        consumerFactory: ConsumerFactory<String, String>,
        notificationRoutingErrorHandler: DefaultErrorHandler,
        retryingRecordTracker: RetryingRecordTracker,
        properties: NotificationRoutingProperties,
    ): ConcurrentKafkaListenerContainerFactory<String, String> {
        requireBackoffWithinPollInterval(properties.retry, consumerFactory.configurationProperties)

        return ConcurrentKafkaListenerContainerFactory<String, String>().apply {
            setConsumerFactory(consumerFactory)
            setCommonErrorHandler(notificationRoutingErrorHandler)
            setRecordInterceptor(retryingRecordTracker)
            containerProperties.setConsumerRebalanceListener(retryingRecordTracker)
        }
    }

    @Bean
    fun retryingRecordTracker(
        properties: NotificationRoutingProperties,
        metrics: NotificationRoutingMetrics,
        clock: Clock,
    ): RetryingRecordTracker {
        return RetryingRecordTracker(
            kindByTopic = mapOf(
                properties.topics.summaryCreated to RoutingJobKind.SUMMARY,
                properties.topics.storyQuarantined to RoutingJobKind.QUARANTINE,
                properties.topics.storyArticlesExcluded to RoutingJobKind.EXCLUSION,
            ),
            metrics = metrics,
            clock = clock,
        )
    }

    @Bean
    fun notificationRoutingErrorHandler(
        kafkaTemplate: KafkaOperations<String, String>,
        properties: NotificationRoutingProperties,
        metrics: NotificationRoutingMetrics,
        retryingRecordTracker: RetryingRecordTracker,
    ): DefaultErrorHandler {
        val deadLetterPublisher = DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
            TopicPartition(properties.dlt.topic, record.partition())
        }
        val recoverer = dltCountingRecoverer(deadLetterPublisher, metrics)

        return DefaultErrorHandler(recoverer, unboundedBackOff(properties.retry)).apply {
            addNotRetryableExceptions(InvalidAiEventMessageException::class.java)
            setRetryListeners(retryingRecordTracker, failureLoggingListener())
        }
    }

    /**
     * 처리에 실패할 때마다 원인을 로그로 남기는 listener를 만드는 함수.
     */
    fun failureLoggingListener(): RetryListener {
        return RetryListener { record, exception, attempt ->
            log.warn(
                "ai event routing failed topic={} partition={} offset={} attempt={}",
                record.topic(), record.partition(), record.offset(), attempt, exception,
            )
        }
    }

    /**
     * 상한 없는 지수 backoff를 만드는 함수.
     */
    fun unboundedBackOff(retry: NotificationRoutingProperties.Retry): ExponentialBackOff {
        return ExponentialBackOff(retry.initialBackoff.toMillis(), retry.multiplier).apply {
            maxInterval = retry.maxBackoff.toMillis()
        }
    }

    /**
     * backoff의 최대 간격과 처리 시간의 여유를 더한 값이 `max.poll.interval.ms`보다 짧은지 확인하는 함수.
     */
    fun requireBackoffWithinPollInterval(
        retry: NotificationRoutingProperties.Retry,
        consumerProperties: Map<String, Any?>,
    ) {
        val key = ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG
        val maxPollInterval = (consumerProperties[key] ?: ConsumerConfig.configDef().defaultValues()[key]).toString().toLong()
        require(retry.maxBackoff.plus(retry.processingAllowance).toMillis() < maxPollInterval) {
            "retry.max-backoff(${retry.maxBackoff})와 retry.processing-allowance(${retry.processingAllowance})의 합은 " +
                "$key(${maxPollInterval}ms)보다 짧아야 합니다"
        }
    }

    /**
     * DLT 발행이 끝난 레코드를 세는 recoverer를 만드는 함수.
     */
    fun dltCountingRecoverer(
        delegate: ConsumerAwareRecordRecoverer,
        metrics: NotificationRoutingMetrics,
    ): ConsumerAwareRecordRecoverer {
        return ConsumerAwareRecordRecoverer { record, consumer, exception ->
            delegate.accept(record, consumer, exception)
            metrics.recordDlt()
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(NotificationRoutingKafkaConfig::class.java)
    }
}

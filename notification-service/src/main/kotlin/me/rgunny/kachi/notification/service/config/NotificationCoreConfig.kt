package me.rgunny.kachi.notification.service.config

import java.time.Clock
import me.rgunny.kachi.notification.application.port.inbound.admin.NotificationAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.dispatch.PublishNotificationDispatchUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.NotificationDltMessageAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.backlog.MeasureNotificationBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.SearchNotificationDltMessagesUseCase
import me.rgunny.kachi.notification.application.port.inbound.operation.ListNotificationOperationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.NotificationOutboxAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.SearchNotificationOutboxesUseCase
import me.rgunny.kachi.notification.application.port.inbound.received.ListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.request.RequestNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.resend.ResendNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.search.SearchNotificationsUseCase
import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageAdminPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.idempotency.NotificationDeduplicationPort
import me.rgunny.kachi.notification.application.port.outbound.operation.NotificationOperationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationDispatchPublisher
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationEventSerializer
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationBacklogPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRequestPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationResendPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.ReceivedNotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxSearchPersistencePort
import me.rgunny.kachi.notification.application.service.NotificationAdminService
import me.rgunny.kachi.notification.application.service.NotificationDltMessageAdminService
import me.rgunny.kachi.notification.application.service.NotificationOutboxAdminService
import me.rgunny.kachi.notification.application.service.OutboxPublishPolicy
import me.rgunny.kachi.notification.application.service.PublishNotificationDispatchService
import me.rgunny.kachi.notification.application.service.RequestNotificationPolicy
import me.rgunny.kachi.notification.application.service.RequestNotificationService
import me.rgunny.kachi.notification.application.service.admin.ResendNotificationService
import me.rgunny.kachi.notification.application.service.backlog.MeasureNotificationBacklogService
import me.rgunny.kachi.notification.application.service.dlt.SearchNotificationDltMessagesService
import me.rgunny.kachi.notification.application.service.outbox.MeasureNotificationOutboxBacklogService
import me.rgunny.kachi.notification.application.service.operation.ListNotificationOperationsService
import me.rgunny.kachi.notification.application.service.outbox.SearchNotificationOutboxesService
import me.rgunny.kachi.notification.application.service.received.ListReceivedNotificationsService
import me.rgunny.kachi.notification.application.service.resend.ResendNotificationsPolicy
import me.rgunny.kachi.notification.application.service.resend.ResendNotificationsService
import me.rgunny.kachi.notification.application.service.search.SearchNotificationsService
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(NotificationServiceProperties::class)
class NotificationCoreConfig {

    @Bean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun requestNotificationPolicy(
        properties: NotificationServiceProperties
    ): RequestNotificationPolicy {
        return RequestNotificationPolicy(
            dedupeTtl = properties.request.dedupeTtl,
            dispatchTopic = properties.dispatch.topic
        )
    }

    @Bean
    fun outboxRetryPolicy(
        properties: NotificationServiceProperties,
    ): RetryPolicy {
        return RetryPolicy(
            maxAttempts = properties.outbox.retry.maxAttempts,
            baseDelay = properties.outbox.retry.baseDelay,
            maxDelay = properties.outbox.retry.maxDelay,
        )
    }

    @Bean
    fun outboxPublishPolicy(
        properties: NotificationServiceProperties,
        outboxRetryPolicy: RetryPolicy,
    ): OutboxPublishPolicy {
        return OutboxPublishPolicy(
            batchSize = properties.outbox.batchSize,
            publisherId = properties.outbox.publisherId,
            retryPolicy = outboxRetryPolicy,
            publishingVisibilityTimeout = properties.outbox.publishingVisibilityTimeout,
        )
    }

    @Bean
    fun requestNotificationUseCase(
        notificationPersistencePort: NotificationPersistencePort,
        requestPersistencePort: NotificationRequestPersistencePort,
        deduplicationPort: NotificationDeduplicationPort,
        eventSerializer: NotificationEventSerializer,
        requestNotificationPolicy: RequestNotificationPolicy,
        clock: Clock,
    ): RequestNotificationUseCase {
        return RequestNotificationService(
            notificationPersistencePort = notificationPersistencePort,
            requestPersistencePort = requestPersistencePort,
            deduplicationPort = deduplicationPort,
            eventSerializer = eventSerializer,
            policy = requestNotificationPolicy,
            clock = clock,
        )
    }

    @Bean
    fun publishNotificationDispatchUseCase(
        outboxPersistencePort: NotificationOutboxPersistencePort,
        dispatchPublisher: NotificationDispatchPublisher,
        outboxPublishPolicy: OutboxPublishPolicy,
        clock: Clock,
    ): PublishNotificationDispatchUseCase {
        return PublishNotificationDispatchService(
            outboxPersistencePort = outboxPersistencePort,
            dispatchPublisher = dispatchPublisher,
            policy = outboxPublishPolicy,
            clock = clock,
        )
    }

    @Bean
    fun measureNotificationBacklogUseCase(
        backlogPersistencePort: NotificationBacklogPersistencePort,
        clock: Clock,
    ): MeasureNotificationBacklogUseCase {
        return MeasureNotificationBacklogService(
            backlogPersistencePort = backlogPersistencePort,
            clock = clock,
        )
    }

    @Bean
    fun measureNotificationOutboxBacklogUseCase(
        outboxPersistencePort: NotificationOutboxPersistencePort,
        clock: Clock,
    ): MeasureNotificationOutboxBacklogUseCase {
        return MeasureNotificationOutboxBacklogService(
            outboxPersistencePort = outboxPersistencePort,
            clock = clock,
        )
    }

    @Bean
    fun notificationOutboxAdminUseCase(
        outboxPersistencePort: NotificationOutboxPersistencePort,
        notificationPersistencePort: NotificationPersistencePort,
        republishPersistencePort: NotificationRepublishPersistencePort,
        clock: Clock,
    ): NotificationOutboxAdminUseCase {
        return NotificationOutboxAdminService(
            outboxPersistencePort = outboxPersistencePort,
            notificationPersistencePort = notificationPersistencePort,
            republishPersistencePort = republishPersistencePort,
            clock = clock,
        )
    }

    @Bean
    fun notificationAdminUseCase(
        adminPersistencePort: NotificationAdminPersistencePort,
    ): NotificationAdminUseCase {
        return NotificationAdminService(adminPersistencePort)
    }

    @Bean
    fun searchNotificationsUseCase(
        searchPersistencePort: NotificationSearchPersistencePort,
        notificationPersistencePort: NotificationPersistencePort,
    ): SearchNotificationsUseCase {
        return SearchNotificationsService(searchPersistencePort, notificationPersistencePort)
    }

    @Bean
    fun listReceivedNotificationsUseCase(
        receivedNotificationPersistencePort: ReceivedNotificationPersistencePort,
    ): ListReceivedNotificationsUseCase {
        return ListReceivedNotificationsService(receivedNotificationPersistencePort)
    }

    @Bean
    fun resendNotificationUseCase(
        notificationPersistencePort: NotificationPersistencePort,
        resendPersistencePort: NotificationResendPersistencePort,
        eventSerializer: NotificationEventSerializer,
        requestNotificationPolicy: RequestNotificationPolicy,
        clock: Clock,
    ): ResendNotificationUseCase {
        return ResendNotificationService(
            notificationPersistencePort = notificationPersistencePort,
            resendPersistencePort = resendPersistencePort,
            eventSerializer = eventSerializer,
            policy = requestNotificationPolicy,
            clock = clock,
        )
    }

    @Bean
    fun resendNotificationsPolicy(
        properties: NotificationServiceProperties,
    ): ResendNotificationsPolicy {
        return ResendNotificationsPolicy(publishInterval = properties.resend.publishInterval)
    }

    @Bean
    fun resendNotificationsUseCase(
        notificationPersistencePort: NotificationPersistencePort,
        resendNotificationUseCase: ResendNotificationUseCase,
        resendNotificationsPolicy: ResendNotificationsPolicy,
    ): ResendNotificationsUseCase {
        return ResendNotificationsService(
            notificationPersistencePort = notificationPersistencePort,
            resendNotificationUseCase = resendNotificationUseCase,
            policy = resendNotificationsPolicy,
        )
    }

    @Bean
    fun notificationDltMessageAdminUseCase(
        persistencePort: NotificationDltMessageAdminPersistencePort,
        clock: Clock,
    ): NotificationDltMessageAdminUseCase {
        return NotificationDltMessageAdminService(persistencePort, clock)
    }

    @Bean
    fun searchNotificationDltMessagesUseCase(
        searchPersistencePort: NotificationDltMessageSearchPersistencePort,
    ): SearchNotificationDltMessagesUseCase {
        return SearchNotificationDltMessagesService(searchPersistencePort)
    }

    @Bean
    fun searchNotificationOutboxesUseCase(
        searchPersistencePort: NotificationOutboxSearchPersistencePort,
    ): SearchNotificationOutboxesUseCase {
        return SearchNotificationOutboxesService(searchPersistencePort)
    }

    @Bean
    fun listNotificationOperationsUseCase(
        operationPersistencePort: NotificationOperationPersistencePort,
    ): ListNotificationOperationsUseCase {
        return ListNotificationOperationsService(operationPersistencePort)
    }

}

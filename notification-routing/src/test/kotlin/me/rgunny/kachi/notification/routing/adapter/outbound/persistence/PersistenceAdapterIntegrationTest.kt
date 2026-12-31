package me.rgunny.kachi.notification.routing.adapter.outbound.persistence

import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job.RoutingJobMysqlPersistenceAdapter
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job.RoutingJobRecordMapper
import me.rgunny.kachi.notification.routing.config.NotificationRoutingJdbcConfig
import org.springframework.boot.jooq.test.autoconfigure.JooqTest
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * MySQL persistence adapter 통합 테스트의 공통 설정.
 */
@JooqTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(
    RoutingJobRecordMapper::class,
    RoutingJobMysqlPersistenceAdapter::class,
    NotificationRoutingJdbcConfig::class,
    PersistenceAdapterTestContainersConfig::class,
)
abstract class PersistenceAdapterIntegrationTest

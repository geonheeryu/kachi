package me.rgunny.kachi.notification.routing.adapter.outbound.persistence

import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job.RoutingJobMysqlPersistenceAdapter
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job.RoutingJobRecordMapper
import me.rgunny.kachi.notification.routing.config.NotificationRoutingJdbcConfig
import org.springframework.boot.jooq.test.autoconfigure.JooqTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * MySQL persistence adapter 통합 테스트의 공통 설정.
 *
 * adapter가 JDBC 전용 스레드에서 자기 트랜잭션을 커밋하므로 테스트 스레드의 롤백으로 되돌릴 수 없어 끈다.
 */
@ActiveProfiles("test")
@JooqTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(
    RoutingJobRecordMapper::class,
    RoutingJobMysqlPersistenceAdapter::class,
    NotificationRoutingJdbcConfig::class,
    PersistenceAdapterTestContainersConfig::class,
)
abstract class PersistenceAdapterIntegrationTest

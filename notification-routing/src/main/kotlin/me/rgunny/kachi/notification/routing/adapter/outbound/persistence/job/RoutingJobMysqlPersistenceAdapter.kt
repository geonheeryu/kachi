package me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job

import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.JdbcTransactionRunner
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.RoutingJobs.ROUTING_JOBS
import me.rgunny.kachi.notification.routing.application.port.outbound.job.RoutingJobPersistencePort
import me.rgunny.kachi.notification.routing.domain.RoutingJob
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobConflictException
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import org.jooq.DSLContext
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Repository

/**
 * RoutingJobPersistencePort의 MySQL 구현.
 */
@Repository
class RoutingJobMysqlPersistenceAdapter(
    private val dsl: DSLContext,
    private val transactionRunner: JdbcTransactionRunner,
    private val mapper: RoutingJobRecordMapper,
) : RoutingJobPersistencePort {

    override suspend fun insert(job: RoutingJob): RoutingJob {
        try {
            transactionRunner.run { dsl.insertInto(ROUTING_JOBS).set(mapper.toRecord(job)).execute() }
        } catch (exception: DuplicateKeyException) {
            throw RoutingJobConflictException(job.eventKey, exception)
        }
        return job
    }

    override suspend fun findByEventKey(eventKey: String): RoutingJob? {
        val record = transactionRunner.run {
            dsl.selectFrom(ROUTING_JOBS).where(ROUTING_JOBS.EVENT_KEY.eq(eventKey)).fetchOne()
        }
        return record?.let(mapper::toDomain)
    }

    override suspend fun saveTransition(previous: RoutingJob, next: RoutingJob): RoutingJob {
        require(previous.id == next.id) { "transition must keep job id. previous=${previous.id}, next=${next.id}" }

        val updated = transactionRunner.run {
            dsl.update(ROUTING_JOBS)
                .set(ROUTING_JOBS.STATUS, next.status.name)
                .set(ROUTING_JOBS.CURSOR, next.cursor)
                .set(ROUTING_JOBS.TARGET_COUNT, next.targetCount)
                .set(ROUTING_JOBS.PUBLISHED_COUNT, next.publishedCount)
                .set(ROUTING_JOBS.UPDATED_AT, next.updatedAt)
                .set(ROUTING_JOBS.COMPLETED_AT, next.completedAt)
                .where(ROUTING_JOBS.ID.eq(previous.id.id))
                .and(ROUTING_JOBS.STATUS.eq(previous.status.name))
                .and(ROUTING_JOBS.CURSOR.isNotDistinctFrom(previous.cursor))
                .execute()
        }
        if (updated == 0) {
            throw RoutingJobTransitionConflictException(previous.eventKey, previous.cursor)
        }
        return next
    }
}

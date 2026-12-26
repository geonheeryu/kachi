package me.rgunny.kachi.notification.routing.adapter.outbound.persistence.job

import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.jooq.tables.records.RoutingJobsRecord
import me.rgunny.kachi.notification.routing.domain.RoutingJob
import me.rgunny.kachi.notification.routing.domain.RoutingJobId
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.domain.RoutingJobStatus
import org.springframework.stereotype.Component

/**
 * RoutingJob domain <-> `routing_jobs` 행 매퍼.
 */
@Component
class RoutingJobRecordMapper {

    fun toRecord(job: RoutingJob): RoutingJobsRecord {
        return RoutingJobsRecord().apply {
            id = job.id.id
            eventKey = job.eventKey
            kind = job.kind.name
            storyId = job.storyId
            status = job.status.name
            cursor = job.cursor
            targetCount = job.targetCount
            publishedCount = job.publishedCount
            createdAt = job.createdAt
            updatedAt = job.updatedAt
            completedAt = job.completedAt
        }
    }

    fun toDomain(record: RoutingJobsRecord): RoutingJob {
        return RoutingJob.restore(
            id = RoutingJobId.of(record.id),
            eventKey = record.eventKey,
            kind = RoutingJobKind.valueOf(record.kind),
            storyId = record.storyId,
            status = RoutingJobStatus.valueOf(record.status),
            cursor = record.cursor,
            targetCount = record.targetCount,
            publishedCount = record.publishedCount,
            createdAt = record.createdAt,
            updatedAt = record.updatedAt,
            completedAt = record.completedAt,
        )
    }
}

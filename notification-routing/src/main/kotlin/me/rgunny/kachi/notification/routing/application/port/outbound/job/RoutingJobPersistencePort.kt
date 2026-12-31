package me.rgunny.kachi.notification.routing.application.port.outbound.job

import me.rgunny.kachi.notification.routing.domain.RoutingJob

/**
 * routing job 저장소의 출력 포트.
 *
 * 같은 eventKey의 job이 이미 있으면 [insert]는 RoutingJobConflictException을 던진다.
 */
interface RoutingJobPersistencePort {

    suspend fun insert(job: RoutingJob): RoutingJob

    suspend fun findByEventKey(eventKey: String): RoutingJob?

    /**
     * 저장된 job이 [previous]와 id, status, cursor가 같을 때만 [next]로 바꾸는 함수.
     *
     * 조건이 어긋나면 RoutingJobTransitionConflictException을 던진다.
     */
    suspend fun saveTransition(previous: RoutingJob, next: RoutingJob): RoutingJob
}

package me.rgunny.kachi.collector.adapter.inbound.collection

import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult
import java.time.Instant

/**
 * lock을 쥐고 실행 중인 뉴스 수집 작업의 최소 메타데이터.
 */
data class RunningNewsCollection(
    val startedAt: Instant
)

/**
 * 뉴스 수집 요청의 처리 상태 결과.
 */
sealed interface NewsCollectionExecutionResult {

    /**
     * lock을 획득해 수집 유스케이스를 실행한 결과.
     */
    data class Started(
        val result: CollectionRunResult
    ) : NewsCollectionExecutionResult

    /**
     * 다른 뉴스 수집이 이미 실행 중이라 이번 요청을 건너뛴 결과.
     */
    data class AlreadyRunning(
        val runningCollection: RunningNewsCollection
    ) : NewsCollectionExecutionResult

    /**
     * lock을 확인할 수 없어 수집을 시작하지 않은 결과.
     */
    data class LockUnavailable(
        val cause: Throwable
    ) : NewsCollectionExecutionResult
}

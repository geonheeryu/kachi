package me.rgunny.kachi.collector.adapter.outbound.outbox

import org.apache.kafka.common.InvalidRecordException
import org.apache.kafka.common.errors.RecordBatchTooLargeException
import org.apache.kafka.common.errors.RecordTooLargeException
import org.apache.kafka.common.errors.SerializationException

/**
 * 재시도가 무의미한 Kafka 전송 실패를 가려내는 classifier.
 *
 * 원인이 그 행의 내용인 실패만 재시도하지 않는다.
 * 권한과 topic처럼 설정이나 broker의 상태가 원인인 실패는 Kafka의 분류([org.apache.kafka.common.errors.RetriableException])와 달라도 재시도한다.
 * KafkaTemplate은 실패를 한 번 감싸 돌려주므로 cause 체인을 끝까지 훑는다.
 */
object KafkaPublishFailureClassifier {

    fun isRetryable(exception: Throwable): Boolean {
        return !exception.hasCauseMatching {
            it is RecordTooLargeException ||
                it is RecordBatchTooLargeException ||
                it is InvalidRecordException ||
                it is SerializationException
        }
    }

    private fun Throwable.hasCauseMatching(predicate: (Throwable) -> Boolean): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (predicate(current)) {
                return true
            }
            current = current.cause
        }
        return false
    }
}

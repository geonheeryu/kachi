package me.rgunny.kachi.collector.adapter.outbound.outbox

import org.apache.kafka.common.InvalidRecordException
import org.apache.kafka.common.errors.RecordBatchTooLargeException
import org.apache.kafka.common.errors.RecordTooLargeException
import org.apache.kafka.common.errors.SerializationException

/**
 * 재시도가 무의미한 Kafka 전송 실패를 가려내는 classifier.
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

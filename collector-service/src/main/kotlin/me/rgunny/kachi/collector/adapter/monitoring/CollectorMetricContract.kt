package me.rgunny.kachi.collector.adapter.monitoring

/**
 * collector-service 업무 지표의 이름, tag key, tag 값 계약.
 */
object CollectorMetricContract {

    const val RUN = "kachi.collector.run"
    const val RUN_DURATION = "kachi.collector.run.duration"
    const val ARTICLES = "kachi.collector.articles"
    const val PROVIDER_CALL = "kachi.collector.provider.call"
    const val PROVIDER_CALL_DURATION = "kachi.collector.provider.call.duration"
    const val PROVIDER_ITEMS_DROPPED = "kachi.collector.provider.items.dropped"
    const val EXCERPT_LOOKUP = "kachi.collector.excerpt.lookup"
    const val OUTBOX_PENDING_OLDEST_AGE = "kachi.collector.outbox.pending.oldest.age"
    const val OUTBOX_DEAD_COUNT = "kachi.collector.outbox.dead.count"
    const val OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP = "kachi.collector.outbox.backlog.last.success.timestamp"

    const val TAG_RESULT = "result"
    const val TAG_PROVIDER = "provider"
    const val TAG_FAILURE_REASON = "failure_reason"
    const val TAG_REASON = "reason"

    const val RUN_SUCCEEDED = "succeeded"
    const val RUN_PARTIALLY_FAILED = "partially_failed"
    const val RUN_FAILED = "failed"
    const val RUN_ALREADY_RUNNING = "already_running"
    const val RUN_LOCK_UNAVAILABLE = "lock_unavailable"
    const val RUN_ERROR = "error"

    const val ARTICLES_FETCHED = "fetched"
    const val ARTICLES_SAVED = "saved"
    const val ARTICLES_DUPLICATED = "duplicated"
    const val ARTICLES_EXPIRED = "expired"

    const val CALL_SUCCESS = "success"
    const val CALL_FAILED = "failed"
    const val CALL_FAILURE_REASON_NONE = "NONE"

    const val DROP_INCOMPLETE = "incomplete"
    const val DROP_EXCLUDED_PRESS = "excluded_press"

    const val EXCERPT_FOUND = "found"
    const val EXCERPT_NOT_FOUND = "not_found"
    const val EXCERPT_FAILED = "failed"
}

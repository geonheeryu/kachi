package me.rgunny.kachi.ai.adapter.monitoring

/**
 * ai-service 업무 지표의 이름, tag key, tag 값 계약.
 */
object AiMetricContract {

    const val LLM_CALL = "kachi.ai.llm.call"
    const val LLM_CALL_DURATION = "kachi.ai.llm.call.duration"
    const val LLM_TOKENS = "kachi.ai.llm.tokens"
    const val LLM_USAGE_UNKNOWN = "kachi.ai.llm.usage.unknown"
    const val LLM_INPUT_TRUNCATED = "kachi.ai.llm.input.truncated"
    const val LLM_TOKENS_PER_CHAR = "kachi.ai.llm.tokens.per.char"
    const val LLM_MODEL_BLOCKED = "kachi.ai.llm.model.blocked"
    const val LLM_CANDIDATES_AVAILABLE = "kachi.ai.llm.candidates.available"

    const val STORY_ARTICLES = "kachi.ai.story.articles"
    const val STORY_SUMMARY = "kachi.ai.story.summary"
    const val STORY_SUMMARY_VERSIONS = "kachi.ai.story.summary.versions"
    const val STORY_SUMMARY_RUN = "kachi.ai.story.summary.run"
    const val STORY_SUMMARY_DELAY = "kachi.ai.story.summary.delay"
    const val STORY_PENDING_OLDEST_AGE = "kachi.ai.story.pending.oldest.age"
    const val STORY_QUARANTINE_COUNT = "kachi.ai.story.quarantine.count"
    const val STORY_QUARANTINE_OLDEST_AGE = "kachi.ai.story.quarantine.oldest.age"
    const val STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP = "kachi.ai.story.backlog.last.success.timestamp"
    const val STORY_CONSUMER_RETRY_OLDEST_AGE = "kachi.ai.story.consumer.retry.oldest.age"
    const val DLT = "kachi.ai.dlt"
    const val OUTBOX_PENDING_OLDEST_AGE = "kachi.ai.outbox.pending.oldest.age"
    const val OUTBOX_DEAD_COUNT = "kachi.ai.outbox.dead.count"
    const val OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP = "kachi.ai.outbox.backlog.last.success.timestamp"

    const val TAG_MODEL = "model"
    const val TAG_USE = "use"
    const val TAG_RESULT = "result"
    const val TAG_FAILURE_CODE = "failure_code"
    const val TAG_TYPE = "type"
    const val TAG_REASON = "reason"
    const val TAG_TOPIC = "topic"

    /** 저장한 버전의 종류. */
    const val TAG_KIND = "kind"

    /** LLM이 판정한 종류. */
    const val TAG_JUDGED = "judged"

    const val CALL_SUCCESS = "success"
    const val CALL_FAILED = "failed"
    const val CALL_NOT_PERMITTED = "not_permitted"
    const val CALL_FAILURE_CODE_NONE = "NONE"

    const val TOKENS_INPUT = "input"
    const val TOKENS_OUTPUT = "output"

    const val BLOCKED_CIRCUIT_OPEN = "circuit_open"
    const val BLOCKED_COOLDOWN = "cooldown"
    const val BLOCKED_MODEL_HOLD = "model_hold"
    const val BLOCKED_PROVIDER_HOLD = "provider_hold"

    const val ARTICLES_PENDING = "pending"
    const val ARTICLES_REPEATED = "repeated"

    const val SUMMARY_CREATED = "created"
    const val SUMMARY_SKIPPED = "skipped"
    const val SUMMARY_FAILED = "failed"
    const val SUMMARY_REASON_NONE = "NONE"

    const val RUN_COMPLETED = "completed"
    const val RUN_ABORTED = "aborted"
    const val RUN_ALREADY_RUNNING = "already_running"
    const val RUN_LOCK_UNAVAILABLE = "lock_unavailable"
    const val RUN_ERROR = "error"
}

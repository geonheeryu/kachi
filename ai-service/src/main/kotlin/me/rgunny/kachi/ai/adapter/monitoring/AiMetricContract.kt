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
    const val STORY_ARTICLES_DUPLICATED = "kachi.ai.story.articles.duplicated"
    const val STORY_ARTICLES_EXCLUDED = "kachi.ai.story.articles.excluded"
    const val STORY_ARTICLES_RESTORED = "kachi.ai.story.articles.restored"
    const val STORY_ARTICLES_UNREVIEWED_COUNT = "kachi.ai.story.articles.excluded.unreviewed.count"
    const val STORY_ARTICLES_UNREVIEWED_OLDEST_AGE = "kachi.ai.story.articles.excluded.unreviewed.oldest.age"
    const val STORY_SUMMARY = "kachi.ai.story.summary"
    const val STORY_SUMMARY_VERSIONS = "kachi.ai.story.summary.versions"
    const val STORY_SUMMARY_DELAY = "kachi.ai.story.summary.delay"
    const val STORY_SUMMARY_DUE_LAG = "kachi.ai.story.summary.due.lag"
    const val STORY_SUMMARY_STEPS = "kachi.ai.story.summary.steps"
    const val STORY_SUMMARY_STEP_ARTICLES = "kachi.ai.story.summary.step.articles"
    const val STORY_SUMMARY_ROUND_RESTARTS = "kachi.ai.story.summary.round.restarts"
    const val STORY_SPLIT_RESOLVED = "kachi.ai.story.split.resolved"
    const val STORY_SPLIT_PENDING_COUNT = "kachi.ai.story.split.pending.count"
    const val STORY_SPLIT_PENDING_OLDEST_AGE = "kachi.ai.story.split.pending.oldest.age"
    const val STORY_PENDING_OLDEST_AGE = "kachi.ai.story.pending.oldest.age"
    const val STORY_QUARANTINE_COUNT = "kachi.ai.story.quarantine.count"
    const val STORY_QUARANTINE_OLDEST_AGE = "kachi.ai.story.quarantine.oldest.age"
    const val STORY_QUARANTINE_PENDING_ARTICLES = "kachi.ai.story.quarantine.pending.articles"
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
    const val TAG_OUTCOME = "outcome"

    /** 이미 기록한 기사가 지금 다른 story에 놓여 있는지. */
    const val TAG_OTHER_STORY = "other_story"

    /** 저장한 버전이나 묶음의 종류. */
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
    const val SUMMARY_CLOSED = "closed"
    const val SUMMARY_QUARANTINED = "quarantined"
    const val SUMMARY_POSTPONED = "postponed"
    const val SUMMARY_YIELDED = "yielded"
    const val SUMMARY_CLAIM_EXPIRED = "claim_expired"
    const val SUMMARY_CLAIM_LOST = "claim_lost"
    const val SUMMARY_ERROR = "error"

    const val SPLIT_ACCEPTED = "accepted"
    const val SPLIT_REJECTED = "rejected"
    const val SPLIT_REASON_NONE = "NONE"
}

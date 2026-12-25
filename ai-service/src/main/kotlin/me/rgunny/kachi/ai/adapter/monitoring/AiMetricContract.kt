package me.rgunny.kachi.ai.adapter.monitoring

/**
 * ai-service 업무 지표의 이름, tag key, tag 값 계약.
 */
object AiMetricContract {

    const val LLM_CALL = "kachi.ai.llm.call"
    const val LLM_CALL_DURATION = "kachi.ai.llm.call.duration"
    const val LLM_TOKENS = "kachi.ai.llm.tokens"
    const val LLM_USAGE_UNKNOWN = "kachi.ai.llm.usage.unknown"
    const val LLM_MODEL_BLOCKED = "kachi.ai.llm.model.blocked"
    const val LLM_CANDIDATES_AVAILABLE = "kachi.ai.llm.candidates.available"

    const val TAG_MODEL = "model"
    const val TAG_USE = "use"
    const val TAG_RESULT = "result"
    const val TAG_FAILURE_CODE = "failure_code"
    const val TAG_TYPE = "type"
    const val TAG_REASON = "reason"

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
}

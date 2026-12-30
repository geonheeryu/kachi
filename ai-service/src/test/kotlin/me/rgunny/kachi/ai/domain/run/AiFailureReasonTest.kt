package me.rgunny.kachi.ai.domain.run

import kotlin.test.assertEquals
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiFailureReason")
class AiFailureReasonTest {

    @Test
    @DisplayName("LLM 실패 코드를 실패 사유로 옮긴다")
    fun mapFromLlmFailureCode() {
        assertEquals(
            mapOf(
                LlmFailureCode.LLM_TIMEOUT to AiFailureReason.TIMEOUT,
                LlmFailureCode.LLM_RATE_LIMITED to AiFailureReason.RATE_LIMITED,
                LlmFailureCode.LLM_REQUEST_REJECTED to AiFailureReason.CLIENT_ERROR,
                LlmFailureCode.LLM_INPUT_TOO_LARGE to AiFailureReason.CLIENT_ERROR,
                LlmFailureCode.LLM_SERVER_ERROR to AiFailureReason.SERVER_ERROR,
                LlmFailureCode.LLM_NETWORK_ERROR to AiFailureReason.NETWORK_ERROR,
                LlmFailureCode.LLM_INVALID_RESPONSE to AiFailureReason.INVALID_RESPONSE,
                LlmFailureCode.LLM_OUTPUT_TRUNCATED to AiFailureReason.INVALID_RESPONSE,
                LlmFailureCode.LLM_NOT_PERMITTED to AiFailureReason.PROVIDER_UNAVAILABLE,
                LlmFailureCode.LLM_MODEL_NOT_FOUND to AiFailureReason.MODEL_NOT_FOUND,
                LlmFailureCode.LLM_UNAUTHORIZED to AiFailureReason.ACCOUNT_ERROR,
                LlmFailureCode.LLM_PAYMENT_REQUIRED to AiFailureReason.ACCOUNT_ERROR,
                LlmFailureCode.LLM_FORBIDDEN to AiFailureReason.ACCOUNT_ERROR,
                LlmFailureCode.LLM_UNKNOWN_ERROR to AiFailureReason.UNKNOWN
            ),
            LlmFailureCode.entries.associateWith { AiFailureReason.of(it) }
        )
    }
}

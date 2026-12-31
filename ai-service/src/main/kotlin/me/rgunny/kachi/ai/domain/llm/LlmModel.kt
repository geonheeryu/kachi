package me.rgunny.kachi.ai.domain.llm

/**
 * 한 제공자에서 부르는 모델 하나.
 */
enum class LlmModel(
    val provider: LlmProvider,
    val code: String,
    val options: LlmRequestOptions
) {
    GROQ_QWEN3_27B(
        provider = LlmProvider.GROQ,
        code = "qwen/qwen3.8-27b",
        options = LlmRequestOptions(reasoningEffort = ReasoningEffort.OMIT, thinking = Thinking.OMIT)
    ),
    MISTRAL_SMALL_2603(
        provider = LlmProvider.MISTRAL,
        code = "mistral-small-2603",
        options = LlmRequestOptions(reasoningEffort = ReasoningEffort.OMIT, thinking = Thinking.OMIT)
    ),
    OLLAMA_QWEN3_9B(
        provider = LlmProvider.OLLAMA,
        code = "qwen3.5:9b",
        options = LlmRequestOptions(reasoningEffort = ReasoningEffort.NONE, thinking = Thinking.OMIT)
    );

    /**
     * 제공자와 모델을 함께 적은 이름.
     */
    val qualifiedCode: String
        get() = "${provider.code}/$code"
}

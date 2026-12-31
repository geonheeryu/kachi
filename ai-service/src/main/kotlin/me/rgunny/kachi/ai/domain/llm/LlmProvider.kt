package me.rgunny.kachi.ai.domain.llm

/**
 * 한 계정으로 부르는 LLM 서비스 하나.
 */
enum class LlmProvider(
    val code: String,
    val api: LlmApi
) {
    GROQ("groq", LlmApi.OPENAI_CHAT_COMPLETIONS),
    MISTRAL("mistral", LlmApi.OPENAI_CHAT_COMPLETIONS),
    OPENROUTER("openrouter", LlmApi.OPENAI_CHAT_COMPLETIONS),
    TOGETHER("together", LlmApi.OPENAI_CHAT_COMPLETIONS),
    CEREBRAS("cerebras", LlmApi.OPENAI_CHAT_COMPLETIONS),
    OLLAMA("ollama", LlmApi.OPENAI_CHAT_COMPLETIONS),
    MOONSHOT("moonshot", LlmApi.OPENAI_CHAT_COMPLETIONS);

    companion object {

        /**
         * 저장된 code에서 제공자를 되찾는 함수.
         */
        fun ofCode(code: String): LlmProvider {
            return entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("알 수 없는 LLM provider code입니다: $code")
        }
    }
}

package me.rgunny.kachi.ai.domain.llm

/**
 * 용도 하나의 프롬프트와 그 버전.
 *
 * 본문을 바꾸고 [version]을 올리지 않으면 옛 프롬프트로 만든 키워드 확장이 재사용된다.
 */
sealed interface LlmPrompt {
    val use: LlmUse
    val version: PromptVersion
    val system: String

    /** 응답에 허용하는 출력 토큰 상한. */
    val maxTokens: Int
}

package me.rgunny.kachi.ai.domain.llm

/**
 * LLM 실패의 책임 소재.
 */
enum class LlmFailureAttribution {
    /** 이 키워드의 요청이나 응답(거부된 요청 본문, 계약을 어긴 응답). */
    INPUT,

    /** 한 번에 보낸 입력의 양(모델의 입력 한도 초과). */
    BUDGET,

    /** 모델 하나(끝난 제공, 틀린 이름, 끊긴 출력). */
    MODEL,

    /** 계정과 endpoint(인증·결제·한도, 서버 오류, 네트워크, rate limit). */
    PROVIDER,

    /** 책임을 물을 곳 없음(호출 전에 막은 실패). */
    NONE
}

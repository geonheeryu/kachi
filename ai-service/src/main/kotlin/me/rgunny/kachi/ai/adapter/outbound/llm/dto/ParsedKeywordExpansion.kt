package me.rgunny.kachi.ai.adapter.outbound.llm.dto

/**
 * LLM이 반환한 키워드 확장 JSON을 그대로 받는 역직렬화 전용 타입.
 *
 * 빠진 필드는 기본값으로 채운다.
 */
data class ParsedKeywordExpansion(
    val keywords: List<String> = emptyList()
)

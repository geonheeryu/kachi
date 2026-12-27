package me.rgunny.kachi.user.adapter.inbound.web.dto

/**
 * RFC 7517 형식의 공개 키 목록.
 */
data class JwkSetResponse(
    val keys: List<JwkResponse>
)

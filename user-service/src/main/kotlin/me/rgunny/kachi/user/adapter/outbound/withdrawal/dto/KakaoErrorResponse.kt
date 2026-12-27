package me.rgunny.kachi.user.adapter.outbound.withdrawal.dto

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 카카오 API의 오류 응답.
 */
class KakaoErrorResponse(
    @param:JsonProperty("code")
    val code: Int?
)

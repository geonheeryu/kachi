package me.rgunny.kachi.user.adapter.inbound.web.dto

import jakarta.validation.constraints.NotBlank

/**
 * 로그인 코드 교환 API의 요청.
 *
 * data class면 toString에 코드와 난수가 드러난다.
 */
class ExchangeLoginCodeRequest(
    @field:NotBlank(message = "code는 필수입니다")
    val code: String,

    @field:NotBlank(message = "browserKey는 필수입니다")
    val browserKey: String
)

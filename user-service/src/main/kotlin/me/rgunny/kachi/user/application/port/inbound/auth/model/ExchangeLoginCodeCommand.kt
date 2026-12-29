package me.rgunny.kachi.user.application.port.inbound.auth.model

/**
 * 로그인 코드 교환 요청.
 *
 * data class면 toString에 코드와 난수가 드러난다.
 */
class ExchangeLoginCodeCommand(
    val code: String,
    val browserKey: String
)

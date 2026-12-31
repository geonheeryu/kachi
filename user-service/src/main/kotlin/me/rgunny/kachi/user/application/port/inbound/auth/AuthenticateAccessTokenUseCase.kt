package me.rgunny.kachi.user.application.port.inbound.auth

import me.rgunny.kachi.user.application.port.inbound.auth.model.AccessTokenAuthentication

/** access token으로 요청 사용자를 식별하는 유스케이스 포트 */
interface AuthenticateAccessTokenUseCase {

    /** access token으로 요청 사용자를 식별하는 함수(유효한 access token이 아니면 null). */
    fun authenticate(accessToken: String): AccessTokenAuthentication?
}

package me.rgunny.kachi.user.adapter.inbound.web.exception

import me.rgunny.kachi.user.adapter.inbound.web.oauth.OAuth2LoginFailureReason
import org.springframework.security.core.AuthenticationException

/**
 * kachi의 가입 규칙이 거부한 소셜 로그인.
 *
 * Spring Security의 로그인 필터는 [AuthenticationException]만 실패 처리로 넘긴다.
 */
class OAuth2LoginRejectedException(
    val reason: OAuth2LoginFailureReason,
    cause: Throwable
) : AuthenticationException("소셜 로그인을 거부했습니다: reason=$reason", cause)

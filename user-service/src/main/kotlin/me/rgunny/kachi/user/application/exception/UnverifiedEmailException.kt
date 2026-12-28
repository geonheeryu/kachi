package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.AuthProvider

/**
 * provider가 확인하지 않은 이메일로 가입하려는 요청을 거부한 예외.
 */
class UnverifiedEmailException(
    val authProvider: AuthProvider
) : RuntimeException("provider가 확인하지 않은 이메일입니다: authProvider=$authProvider")

package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.AuthProvider

/**
 * 가입하려는 사람의 이메일을 provider가 확인하지 않았다.
 */
class UnverifiedEmailException(
    val authProvider: AuthProvider
) : RuntimeException("provider가 확인하지 않은 이메일입니다: authProvider=$authProvider")

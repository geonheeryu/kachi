package me.rgunny.kachi.gateway.application.exception

/**
 * user-service가 로그인 코드나 refresh token을 받지 않음.
 */
class LoginRejectedException : RuntimeException("user-service가 로그인 정보를 거절했습니다")

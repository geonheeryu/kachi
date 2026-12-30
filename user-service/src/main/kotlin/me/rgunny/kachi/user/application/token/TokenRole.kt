package me.rgunny.kachi.user.application.token

/**
 * 로그인한 방법으로 정해 access token에 담는 역할.
 */
enum class TokenRole {
    USER, // 소셜 로그인
    ADMIN // 관리자 로그인
}

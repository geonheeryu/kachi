package me.rgunny.kachi.user.application.exception

/**
 * 관리자 로그인에 실패했을 때의 예외.
 */
class AdminLoginFailedException : RuntimeException("이메일이나 비밀번호가 올바르지 않습니다")

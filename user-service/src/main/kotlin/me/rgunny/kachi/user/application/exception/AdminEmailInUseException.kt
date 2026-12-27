package me.rgunny.kachi.user.application.exception

/**
 * 관리자로 쓸 이메일을 관리자가 아닌 사용자가 이미 쓰고 있을 때의 예외.
 */
class AdminEmailInUseException : RuntimeException("관리자로 쓸 이메일을 다른 사용자가 쓰고 있습니다")

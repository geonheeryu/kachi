package me.rgunny.kachi.user.application.exception

/**
 * 연결 토큰이 없거나 만료됐을 때의 예외(토큰이 있는지 추측하지 못하게 둘을 구분하지 않음).
 */
class LinkTokenInvalidException : RuntimeException("연결 토큰이 유효하지 않습니다")

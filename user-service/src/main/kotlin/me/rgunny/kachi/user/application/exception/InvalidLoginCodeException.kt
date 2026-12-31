package me.rgunny.kachi.user.application.exception

/**
 * 토큰으로 바꿀 수 없는 로그인 코드를 거부한 예외(코드가 있는지 추측하지 못하게 없는 코드와 난수가 다른 코드를 구분하지 않음).
 */
class InvalidLoginCodeException : RuntimeException("로그인 코드가 유효하지 않습니다")

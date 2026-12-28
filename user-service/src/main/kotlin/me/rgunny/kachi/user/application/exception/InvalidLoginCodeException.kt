package me.rgunny.kachi.user.application.exception

/**
 * 토큰으로 바꿀 수 없는 로그인 코드를 거부한 예외.
 *
 * 코드가 없는 것과 난수가 다른 것을 구분하지 않아, 코드가 있는지 추측할 수 없게 한다.
 */
class InvalidLoginCodeException : RuntimeException("로그인 코드가 유효하지 않습니다")

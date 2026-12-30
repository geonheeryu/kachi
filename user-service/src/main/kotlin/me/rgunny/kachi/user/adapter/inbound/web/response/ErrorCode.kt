package me.rgunny.kachi.user.adapter.inbound.web.response

import org.springframework.http.HttpStatus

enum class ErrorCode(
    val status: HttpStatus,
    val message: String
) {
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다"),
    INACTIVE_USER(HttpStatus.FORBIDDEN, "활성 사용자가 아닙니다"),
    ACCESS_TOKEN_REQUIRED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다"),
    SERVICE_TOKEN_REQUIRED(HttpStatus.UNAUTHORIZED, "서비스 토큰이 필요합니다"),
    SERVICE_CALLER_NOT_ALLOWED(HttpStatus.FORBIDDEN, "이 API를 부를 수 없는 호출자입니다"),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않은 토큰입니다"),
    INVALID_LOGIN_CODE(HttpStatus.UNAUTHORIZED, "로그인 코드가 유효하지 않습니다"),
    ADMIN_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디나 비밀번호가 올바르지 않습니다"),
    SUBSCRIPTION_ACCESS_DENIED(HttpStatus.FORBIDDEN, "구독에 접근할 수 없습니다"),
    DUPLICATE_SUBSCRIPTION(HttpStatus.CONFLICT, "이미 구독 중인 키워드입니다"),
    SUBSCRIPTION_NOT_FOUND(HttpStatus.NOT_FOUND, "구독을 찾을 수 없습니다"),
    CHANNEL_BINDING_NOT_FOUND(HttpStatus.NOT_FOUND, "채널 바인딩을 찾을 수 없습니다"),
    CHANNEL_BINDING_NOT_ACTIVE(HttpStatus.CONFLICT, "연결된 채널이 아닙니다"),
    INVALID_CHANNEL_ADDRESS(HttpStatus.BAD_REQUEST, "채널 주소가 올바르지 않습니다"),
    LINK_TOKEN_INVALID(HttpStatus.BAD_REQUEST, "연결 토큰이 유효하지 않습니다"),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다")
}

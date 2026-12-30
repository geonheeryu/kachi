package me.rgunny.kachi.gateway.adapter.inbound.web

/**
 * gateway가 서비스 대신 답하는 오류.
 */
enum class GatewayError(
    private val message: String
) {

    /** 세션이 없거나 끝남. */
    LOGIN_REQUIRED("로그인이 필요합니다"),

    /** CSRF token이 없거나 다름. */
    INVALID_CSRF_TOKEN("요청을 확인할 수 없습니다"),

    /** 세션 저장소에서 답을 받지 못함. */
    SESSION_UNAVAILABLE("로그인 상태를 확인할 수 없습니다"),

    /** 서비스에서 응답을 받지 못함. */
    UPSTREAM_UNAVAILABLE("서비스가 응답하지 않습니다");

    /** 서비스의 실패 응답과 형식이 같은 본문. */
    val body: Map<String, Any?>
        get() = mapOf(
            "success" to false,
            "data" to null,
            "error" to mapOf("code" to name, "message" to message)
        )
}

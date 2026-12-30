package me.rgunny.kachi.user.adapter.inbound.web.oauth

/**
 * 소셜 로그인이 실패해 화면으로 돌려보낼 때 주소에 싣는 사유.
 */
enum class OAuth2LoginFailureReason(
    val code: String
) {
    /** provider의 화면에서 로그인이나 동의를 취소함. */
    CANCELLED("cancelled"),

    /** 다른 방법으로 가입한 사용자가 이미 쓰는 이메일. */
    EMAIL_IN_USE("email_in_use"),

    /** provider가 확인하지 않은 이메일. */
    EMAIL_UNVERIFIED("email_unverified"),

    /** 그 밖의 실패. */
    FAILED("login_failed")
}

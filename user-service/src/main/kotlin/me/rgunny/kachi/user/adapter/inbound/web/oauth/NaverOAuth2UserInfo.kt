package me.rgunny.kachi.user.adapter.inbound.web.oauth

class NaverOAuth2UserInfo(
    private val attributes: Map<String, Any>
) : OAuth2UserInfo {

    private val response: Map<*, *>
        get() = attributes["response"] as Map<*, *>

    override val providerId: String
        get() = response["id"] as String

    override val email: String
        get() = response["email"] as String

    override val emailVerified: Boolean
        // Naver가 준 주소만 인정 (응답에 없는 확인 여부, 외부 메일로 바꿀 수 있는 연락처 이메일)
        get() = email.endsWith(NAVER_EMAIL_SUFFIX, ignoreCase = true)

    override val nickname: String
        get() = response["nickname"] as? String
            ?: response["name"] as? String
            ?: email.substringBefore("@")

    private companion object {
        const val NAVER_EMAIL_SUFFIX = "@naver.com"
    }
}

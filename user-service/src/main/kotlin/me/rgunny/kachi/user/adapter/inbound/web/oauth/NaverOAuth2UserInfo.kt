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
        // 응답에 확인 여부가 없어, 바꿀 수 있는 외부 메일을 빼고 Naver가 준 주소만 인정
        get() = email.endsWith(NAVER_EMAIL_SUFFIX, ignoreCase = true)

    override val nickname: String
        get() = response["nickname"] as? String
            ?: response["name"] as? String
            ?: email.substringBefore("@")

    private companion object {
        const val NAVER_EMAIL_SUFFIX = "@naver.com"
    }
}

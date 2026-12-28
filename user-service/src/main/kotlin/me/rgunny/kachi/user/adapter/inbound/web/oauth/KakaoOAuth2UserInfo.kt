package me.rgunny.kachi.user.adapter.inbound.web.oauth

class KakaoOAuth2UserInfo(
    private val attributes: Map<String, Any>
) : OAuth2UserInfo {

    private val kakaoAccount: Map<*, *>
        get() = attributes["kakao_account"] as Map<*, *>

    override val providerId: String
        get() = attributes["id"].toString()

    override val email: String
        get() = kakaoAccount["email"] as String

    override val emailVerified: Boolean
        // 다른 카카오계정이 쓰게 되어 is_email_valid가 false가 된 이메일 제외
        get() = kakaoAccount["is_email_verified"] == true && kakaoAccount["is_email_valid"] == true

    override val nickname: String
        get() {
            val profile = kakaoAccount["profile"] as? Map<*, *>

            return profile?.get("nickname") as? String ?: email.substringBefore("@")
        }
}

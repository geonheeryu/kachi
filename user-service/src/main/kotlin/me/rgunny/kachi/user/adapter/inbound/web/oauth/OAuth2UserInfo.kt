package me.rgunny.kachi.user.adapter.inbound.web.oauth

/**
 * provider마다 다른 OAuth2 사용자 응답을 application 계층에 넘길 공통 형태로 읽는 어댑터 모델.
 */
interface OAuth2UserInfo {
    val providerId: String
    val email: String

    /**
     * 이메일이 로그인한 사람의 것임을 provider가 확인했는지 여부.
     *
     * 응답에 확인한 표시가 없으면 false다.
     */
    val emailVerified: Boolean

    val nickname: String
}

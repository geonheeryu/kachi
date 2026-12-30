package me.rgunny.kachi.gateway.application.port.inbound.session

/**
 * 세션으로 서비스에 보낼 access token을 얻는 입력 포트.
 */
interface GetAccessTokenUseCase {

    /**
     * 끝나지 않은 access token을 돌려주는 함수.
     *
     * 다시 로그인해야 하면 [me.rgunny.kachi.gateway.application.exception.LoginExpiredException]을 던진다.
     */
    fun get(sessionId: String): String
}

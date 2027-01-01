package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId
import java.time.Instant

/** 토큰 생성과 검증 기능을 application 계층에 제공하는 출력 포트 */
interface TokenPort {

    fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken

    fun issueRefreshToken(userId: UserId): IssuedToken

    /** [expiresAt]에 만료되는 refresh token을 발급하는 함수(이미 지난 시각이면 null). */
    fun issueRefreshToken(userId: UserId, expiresAt: Instant): IssuedToken?

    /** 토큰의 서명, 만료 시각, 필수 claim을 확인하고 내용을 읽는 함수(유효하지 않으면 null). */
    fun parseToken(token: String): ParsedToken?
}

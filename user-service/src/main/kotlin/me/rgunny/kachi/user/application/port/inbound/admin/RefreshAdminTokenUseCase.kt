package me.rgunny.kachi.user.application.port.inbound.admin

import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult

/**
 * refresh token으로 관리자의 토큰을 재발급하는 유스케이스 포트.
 */
interface RefreshAdminTokenUseCase {

    /**
     * 받은 refresh token을 새 토큰으로 바꾸는 함수(받을 수 없는 토큰이면 [InvalidTokenException]을 던짐).
     *
     * 새 refresh token도 처음 로그인한 때부터 센 시각에 만료된다.
     */
    fun refresh(command: RefreshAdminTokenCommand): RefreshAdminTokenResult
}

package me.rgunny.kachi.user.application.port.inbound.admin

import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand

/**
 * 관리자의 refresh token을 폐기하는 유스케이스 포트.
 */
interface LogoutAdminUseCase {

    /**
     * 받은 refresh token을 폐기하는 함수(refresh token이 아니거나 만료됐으면 [InvalidTokenException]을 던짐).
     *
     * 이미 폐기했거나 재발급으로 바뀐 토큰이어도 성공하며, 재발급으로 나간 새 토큰은 남는다.
     */
    fun logout(command: LogoutAdminCommand)
}

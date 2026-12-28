package me.rgunny.kachi.user.application.port.inbound.admin

import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult

/**
 * 로그인 아이디와 비밀번호로 관리자를 확인하고 access token을 발급하는 유스케이스 포트.
 */
interface LoginAdminUseCase {

    /**
     * 관리자의 access token을 발급하는 함수.
     *
     * 실패하면 원인을 구분하지 않고 [AdminLoginFailedException]을 던진다.
     * 실패하는 데 걸리는 시간은 원인마다 달라 로그인 아이디가 맞는지 드러난다(ADR 075).
     */
    fun login(command: LoginAdminCommand): LoginAdminResult
}

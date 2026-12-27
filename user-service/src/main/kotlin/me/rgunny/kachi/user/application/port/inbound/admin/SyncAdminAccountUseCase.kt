package me.rgunny.kachi.user.application.port.inbound.admin

import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand

/**
 * 관리자 계정을 설정에 적힌 하나로 맞추는 유스케이스 포트.
 */
interface SyncAdminAccountUseCase {

    /**
     * 설정의 관리자를 만들거나 비밀번호를 맞추고, 설정에 없는 관리자를 지우는 함수.
     *
     * 지운 관리자의 구독과 채널 바인딩은 되살릴 수 없다.
     */
    fun sync(command: SyncAdminAccountCommand)
}

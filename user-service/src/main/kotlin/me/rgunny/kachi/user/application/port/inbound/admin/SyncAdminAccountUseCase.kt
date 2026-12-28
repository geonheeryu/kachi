package me.rgunny.kachi.user.application.port.inbound.admin

import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand

/**
 * 관리자를 설정에 맞추는 유스케이스 포트.
 */
interface SyncAdminAccountUseCase {

    /**
     * 관리자를 만들거나 로그인 아이디와 비밀번호를 설정으로 바꾸는 함수.
     *
     * 함께 뜬 다른 인스턴스가 관리자를 먼저 만들면 저장소 제약 위반으로 실패하고, 다시 부르면 그 관리자를 맞춘다.
     */
    fun sync(command: SyncAdminAccountCommand)
}

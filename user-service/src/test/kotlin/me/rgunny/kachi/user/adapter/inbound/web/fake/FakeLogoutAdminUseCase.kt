package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.admin.LogoutAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand

/**
 * 늘 성공하는 가짜 관리자 로그아웃.
 */
class FakeLogoutAdminUseCase : LogoutAdminUseCase {

    override fun logout(command: LogoutAdminCommand) = Unit
}

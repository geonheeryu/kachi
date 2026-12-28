package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.UserId

/**
 * 메모리 관리자 저장소.
 */
class FakeAdminPersistencePort(private var admin: Admin? = null) : AdminPersistencePort {

    override fun findId(): UserId? = admin?.id

    override fun find(): Admin? = admin

    override fun findForUpdate(): Admin? = admin

    override fun save(admin: Admin) {
        this.admin = admin
    }
}

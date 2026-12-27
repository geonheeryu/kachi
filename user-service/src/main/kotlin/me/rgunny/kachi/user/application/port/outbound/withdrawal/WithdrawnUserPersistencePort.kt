package me.rgunny.kachi.user.application.port.outbound.withdrawal

import me.rgunny.kachi.user.domain.WithdrawnUser

/**
 * 탈퇴한 사용자 저장소의 출력 포트.
 */
interface WithdrawnUserPersistencePort {

    fun save(withdrawnUser: WithdrawnUser)
}

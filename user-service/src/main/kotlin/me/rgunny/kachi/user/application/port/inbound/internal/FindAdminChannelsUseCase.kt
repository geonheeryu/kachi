package me.rgunny.kachi.user.application.port.inbound.internal

import me.rgunny.kachi.user.application.port.inbound.internal.model.UserChannelsResult

/**
 * 관리자에게 보내는 알림의 수신자를 찾는 유스케이스 포트.
 */
interface FindAdminChannelsUseCase {

    /** 관리자와 ACTIVE 바인딩이 있는 채널을 찾는 함수(관리자나 그런 채널이 없으면 null). */
    fun findAdminChannels(): UserChannelsResult?
}

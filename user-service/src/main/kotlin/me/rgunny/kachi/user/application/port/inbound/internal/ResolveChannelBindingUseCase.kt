package me.rgunny.kachi.user.application.port.inbound.internal

import me.rgunny.kachi.user.application.port.inbound.internal.model.ResolveChannelBindingQuery
import me.rgunny.kachi.user.application.port.inbound.internal.model.ResolvedChannelBindingResult

/**
 * 수신자와 채널로 수신 주소를 찾는 유스케이스(ACTIVE 바인딩만 주소를 돌려줌).
 */
interface ResolveChannelBindingUseCase {

    fun resolve(query: ResolveChannelBindingQuery): ResolvedChannelBindingResult
}

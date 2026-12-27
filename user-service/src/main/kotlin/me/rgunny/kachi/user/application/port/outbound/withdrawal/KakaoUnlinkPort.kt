package me.rgunny.kachi.user.application.port.outbound.withdrawal

import me.rgunny.kachi.user.application.port.outbound.withdrawal.model.KakaoUnlinkResult
import me.rgunny.kachi.user.domain.ProviderUserId

/**
 * 카카오에 앱과 사용자의 연결 해제를 요청하는 출력 포트.
 */
interface KakaoUnlinkPort {

    /**
     * 회원번호 하나의 연결 해제를 요청하는 함수.
     *
     * 카카오가 응답하지 않거나 오류로 응답해도 예외를 던지지 않는다.
     */
    fun unlink(kakaoMemberId: ProviderUserId): KakaoUnlinkResult
}

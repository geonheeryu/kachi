package me.rgunny.kachi.user.application.port.outbound.withdrawal

import me.rgunny.kachi.user.domain.KakaoUnlinkRequest
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.UserId

/**
 * 카카오 연결 해제 대기 저장소의 출력 포트.
 */
interface KakaoUnlinkRequestPersistencePort {

    /**
     * 연결 해제 대기를 저장하는 함수.
     *
     * 탈퇴한 사용자를 먼저 저장하지 않았거나, 같은 카카오 회원번호의 대기가 남아 있으면 실패한다.
     */
    fun save(request: KakaoUnlinkRequest)

    /**
     * 오래된 대기부터 [limit]개까지 읽는 함수.
     *
     * [after]가 있으면 그 대기의 다음부터 읽는다.
     */
    fun findOldest(after: KakaoUnlinkRequest?, limit: Int): List<KakaoUnlinkRequest>

    /**
     * 트랜잭션이 끝날 때까지 대기 하나를 혼자 처리하게 하는 조회 함수.
     *
     * 다른 트랜잭션이 잡고 있으면 기다리지 않고 null을 돌려준다.
     */
    fun findByUserIdForUpdateSkipLocked(userId: UserId): KakaoUnlinkRequest?

    fun deleteByUserId(userId: UserId)

    /**
     * 같은 카카오 회원번호의 대기를 지우는 함수.
     *
     * 다른 트랜잭션이 잡고 있으면 끝날 때까지 기다린다.
     * 이 트랜잭션이 처음 조회한 뒤에 커밋된 대기는 찾지 못해 지우지 않는다.
     */
    fun deleteByKakaoMemberId(kakaoMemberId: ProviderUserId)
}

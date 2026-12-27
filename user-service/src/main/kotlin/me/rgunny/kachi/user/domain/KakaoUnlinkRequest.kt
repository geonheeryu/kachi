package me.rgunny.kachi.user.domain

import java.time.Instant

/**
 * 탈퇴한 사용자의 카카오 연결 해제 대기.
 */
class KakaoUnlinkRequest private constructor(
    val userId: UserId,
    val kakaoMemberId: ProviderUserId,
    /** 탈퇴 일시. */
    val requestedAt: Instant
) {

    companion object {
        fun create(userId: UserId, kakaoMemberId: ProviderUserId, requestedAt: Instant): KakaoUnlinkRequest {
            return KakaoUnlinkRequest(userId = userId, kakaoMemberId = kakaoMemberId, requestedAt = requestedAt)
        }

        fun restore(userId: UserId, kakaoMemberId: ProviderUserId, requestedAt: Instant): KakaoUnlinkRequest {
            return KakaoUnlinkRequest(userId = userId, kakaoMemberId = kakaoMemberId, requestedAt = requestedAt)
        }
    }
}

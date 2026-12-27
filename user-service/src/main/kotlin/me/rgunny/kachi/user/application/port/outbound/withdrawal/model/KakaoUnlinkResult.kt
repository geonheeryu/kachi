package me.rgunny.kachi.user.application.port.outbound.withdrawal.model

/**
 * 카카오 연결 해제 요청의 결과.
 */
enum class KakaoUnlinkResult {

    /** 연결이 없는 상태(방금 끊었거나 이미 끊긴 경우). */
    UNLINKED,

    /** 카카오가 휴면이거나 없는 계정이라고 답한 상태. */
    ACCOUNT_UNAVAILABLE,

    /** 연결을 끊지 못했고 다시 요청할 수 있는 상태. */
    FAILED
}

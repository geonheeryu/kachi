package me.rgunny.kachi.user.domain

/**
 * 바인딩의 생명주기(주소는 ACTIVE일 때만 있음).
 */
enum class ChannelBindingStatus {
    /** 연결 토큰을 발급했고 주소가 아직 없는 상태. */
    PENDING,

    /** 주소가 있고 발송할 수 있는 상태. */
    ACTIVE,

    /** 사용자가 해지해 주소를 지운 상태. */
    REVOKED
}

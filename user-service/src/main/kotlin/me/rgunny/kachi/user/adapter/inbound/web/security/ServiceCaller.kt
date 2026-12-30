package me.rgunny.kachi.user.adapter.inbound.web.security

/** 서비스 토큰으로 internal API를 부르는 호출자. */
enum class ServiceCaller {
    COLLECTOR,
    AI,
    ROUTING,
    WORKER,
    GATEWAY,

    /** Telegram 연결 링크의 토큰과 chat id를 전하는 봇 수신기. */
    TELEGRAM_BINDING;

    /** 인가 규칙에 쓰는 권한 이름. */
    val authority: String get() = "SERVICE_$name"
}

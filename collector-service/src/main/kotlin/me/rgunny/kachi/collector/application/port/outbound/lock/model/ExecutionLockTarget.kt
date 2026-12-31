package me.rgunny.kachi.collector.application.port.outbound.lock.model

/**
 * lock으로 보호하는 실행 단위.
 */
interface ExecutionLockTarget {

    /**
     * 서비스 이름을 앞에 두어 lock을 식별하는 값.
     */
    val key: String

    val scope: ExecutionLockScope
}

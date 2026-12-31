package me.rgunny.kachi.collector.application.exception

/**
 * collector-service application 예외가 노출하는 에러 코드 규약.
 */
interface CollectorErrorCode {
    val code: String
    val message: String
}

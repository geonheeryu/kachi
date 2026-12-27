package me.rgunny.kachi.notification.routing.adapter.outbound.persistence

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.springframework.transaction.support.TransactionTemplate

/**
 * JDBC 전용 스레드에서 트랜잭션 하나를 실행하는 실행기.
 *
 * Spring 트랜잭션은 스레드에 묶이므로 블록 안에서 다른 스레드로 옮기지 않는다.
 * 연결의 autoCommit이 꺼져 있어 이 실행기 밖의 쓰기는 오류 없이 롤백된다(ADR 064).
 */
class JdbcTransactionRunner(
    private val dispatcher: CoroutineDispatcher,
    private val transactionTemplate: TransactionTemplate,
) {

    suspend fun <T> run(block: () -> T): T = withContext(dispatcher) {
        transactionTemplate.execute { block() }
    }
}

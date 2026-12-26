package me.rgunny.kachi.notification.service.adapter.outbound.persistence

import com.mongodb.MongoException
import kotlinx.coroutines.delay
import org.springframework.dao.DataAccessException

private const val WRITE_CONFLICT_CODE = 112
private const val CONFLICT_RETRIES = 3
private const val CONFLICT_RETRY_DELAY_MILLIS = 50L

/**
 * 같은 행을 함께 바꾼 트랜잭션 가운데 진 쪽의 예외인지 확인하는 함수.
 */
internal fun Throwable.isMongoWriteConflict(): Boolean {
    return generateSequence(this) { it.cause }
        .any { it is MongoException && it.code == WRITE_CONFLICT_CODE }
}

/**
 * write conflict로 진 트랜잭션을 처음부터 다시 하는 함수.
 *
 * [transaction]은 한 번 부를 때마다 새 트랜잭션을 여는 것이 전제다.
 * 커밋의 실패는 저장됐는지 알 수 없어 다시 하지 않으며, Spring이 `TransactionSystemException`으로 던진다.
 */
internal suspend fun <T> retryOnWriteConflict(transaction: suspend () -> T): T {
    repeat(CONFLICT_RETRIES) {
        try {
            return transaction()
        } catch (exception: DataAccessException) {
            if (!exception.isMongoWriteConflict()) {
                throw exception
            }
        }
        delay(CONFLICT_RETRY_DELAY_MILLIS)
    }
    return transaction()
}

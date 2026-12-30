package me.rgunny.kachi.ai.adapter.outbound.persistence

import com.mongodb.MongoException
import org.springframework.dao.DataAccessException

private const val WRITE_CONFLICT_CODE = 112

/**
 * 같은 document를 함께 바꾼 트랜잭션에 졌으면 [stale]을 돌려주는 함수.
 *
 * MongoDB는 트랜잭션 안에서 진 쪽을 조건 불일치가 아니라 예외로 알린다.
 * 커밋의 실패는 저장됐는지 알 수 없어 그대로 던진다.
 */
internal suspend fun <T> staleOnWriteConflict(stale: T, transaction: suspend () -> T): T {
    return try {
        transaction()
    } catch (exception: DataAccessException) {
        if (!exception.isMongoWriteConflict()) {
            throw exception
        }

        stale
    }
}

private fun Throwable.isMongoWriteConflict(): Boolean {
    return generateSequence(this) { it.cause }
        .any { it is MongoException && it.code == WRITE_CONFLICT_CODE }
}

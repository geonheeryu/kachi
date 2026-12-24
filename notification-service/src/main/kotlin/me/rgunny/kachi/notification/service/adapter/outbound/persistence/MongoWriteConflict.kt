package me.rgunny.kachi.notification.service.adapter.outbound.persistence

import com.mongodb.MongoException

private const val WRITE_CONFLICT_CODE = 112

/**
 * 같은 document를 함께 바꾼 트랜잭션 가운데 진 쪽의 예외인지 확인하는 함수.
 */
internal fun Throwable.isMongoWriteConflict(): Boolean {
    return generateSequence(this) { it.cause }
        .any { it is MongoException && it.code == WRITE_CONFLICT_CODE }
}

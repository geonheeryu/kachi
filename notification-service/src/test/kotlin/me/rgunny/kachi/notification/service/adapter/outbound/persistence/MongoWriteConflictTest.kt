package me.rgunny.kachi.notification.service.adapter.outbound.persistence

import com.mongodb.MongoException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.TransactionSystemException

@DisplayName("write conflict 재시도")
class MongoWriteConflictTest {

    private var calls = 0

    @Test
    @DisplayName("write conflict로 진 트랜잭션은 다시 해서 결과를 돌려준다")
    fun retryConflict() = runBlocking {
        val result = retryOnWriteConflict {
            calls += 1
            if (calls == 1) {
                throw DataIntegrityViolationException("write conflict", WRITE_CONFLICT)
            }
            "saved"
        }

        assertEquals("saved", result)
        assertEquals(2, calls)
    }

    @Test
    @DisplayName("write conflict가 이어지면 세 번 다시 한 뒤 예외를 던진다")
    fun stopAfterRetries() {
        assertFailsWith<DataIntegrityViolationException> {
            failWith(DataIntegrityViolationException("write conflict", WRITE_CONFLICT))
        }

        assertEquals(4, calls)
    }

    @Test
    @DisplayName("커밋의 실패는 원인이 write conflict여도 다시 하지 않는다")
    fun keepCommitFailure() {
        assertFailsWith<TransactionSystemException> {
            failWith(TransactionSystemException("commit failed", WRITE_CONFLICT))
        }

        assertEquals(1, calls)
    }

    @Test
    @DisplayName("write conflict가 아닌 저장 실패는 다시 하지 않는다")
    fun keepOtherFailure() {
        assertFailsWith<DataAccessResourceFailureException> {
            failWith(DataAccessResourceFailureException("connection refused"))
        }

        assertEquals(1, calls)
    }

    private fun failWith(exception: RuntimeException) = runBlocking {
        retryOnWriteConflict<Unit> {
            calls += 1
            throw exception
        }
    }

    private companion object {
        val WRITE_CONFLICT = MongoException(112, "WriteConflict")
    }
}

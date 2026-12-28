package me.rgunny.kachi.collector.application.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.fake.FakeProviderKeywordCursorPersistencePort
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("ProviderKeywordRotation")
class ProviderKeywordRotationTest {

    private val cursor = FakeProviderKeywordCursorPersistencePort()
    private val rotation = ProviderKeywordRotation(cursor)
    private val keywords = listOf("C", "A", "D").map { CollectedKeyword.of(it) }

    @Nested
    @DisplayName("order()")
    inner class Order {

        @Test
        @DisplayName("cursor가 없으면 값 순서다")
        fun orderByValueWithoutCursor() = runBlocking {
            assertEquals(listOf("A", "C", "D"), order())
        }

        @Test
        @DisplayName("cursor의 키워드가 없어졌으면 그다음 키워드부터 한 바퀴 돈다")
        fun startFromNextWhenCursorKeywordIsGone() = runBlocking {
            cursor.cursors[NewsSource.NAVER] = CollectedKeyword.of("B")

            assertEquals(listOf("C", "D", "A"), order())
        }

        @Test
        @DisplayName("cursor보다 뒤에 키워드가 없으면 처음부터 돈다")
        fun startFromFirstWhenCursorIsPastTheEnd() = runBlocking {
            cursor.cursors[NewsSource.NAVER] = CollectedKeyword.of("Z")

            assertEquals(listOf("A", "C", "D"), order())
        }

        @Test
        @DisplayName("취소는 실패로 삼키지 않는다")
        fun propagateCancellation() {
            cursor.failure = CancellationException("취소")

            assertFailsWith<CancellationException> { runBlocking { order() } }
        }

        private suspend fun order(): List<String> {
            return rotation.order(NewsSource.NAVER, keywords).map { it.value }
        }
    }
}

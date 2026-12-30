package me.rgunny.kachi.story.domain

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.random.Random
import me.rgunny.kachi.story.fixture.StoryTestFixture.embedding
import me.rgunny.kachi.story.fixture.StoryTestFixture.unitEmbedding
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("Embedding")
class EmbeddingTest {

    @Nested
    @DisplayName("of()")
    inner class Of {

        @Test
        @DisplayName("모델 차원과 다른 배열은 거부한다")
        fun rejectWrongDimension() {
            assertFailsWith<IllegalArgumentException> { Embedding.of(EmbeddingModel.BGE_M3, FloatArray(3)) }
        }

        @Test
        @DisplayName("NaN·무한 값은 거부한다")
        fun rejectNonFinite() {
            val values = FloatArray(EmbeddingModel.BGE_M3.dimension).also { it[0] = Float.NaN }

            assertFailsWith<IllegalArgumentException> { Embedding.of(EmbeddingModel.BGE_M3, values) }
        }

        @Test
        @DisplayName("배열은 복사해 두므로 밖에서 바꿔도 값이 변하지 않는다")
        fun copyValues() {
            val values = FloatArray(EmbeddingModel.BGE_M3.dimension).also { it[0] = 1f }
            val embedding = Embedding.of(EmbeddingModel.BGE_M3, values)

            values[0] = 5f
            embedding.values[0] = 7f

            assertEquals(1f, embedding.values[0])
        }
    }

    @Nested
    @DisplayName("cosine()")
    inner class Cosine {

        @Test
        @DisplayName("같은 방향은 1, 직교는 0, 반대는 -1이다")
        fun computeCosine() {
            assertEquals(1.0, embedding(1f, 0f).cosine(embedding(2f, 0f)), 1e-6)
            assertEquals(0.0, embedding(1f, 0f).cosine(embedding(0f, 1f)), 1e-6)
            assertEquals(-1.0, embedding(1f, 0f).cosine(embedding(-1f, 0f)), 1e-6)
        }

        @Test
        @DisplayName("영벡터와의 유사도는 0이다")
        fun zeroVector() {
            assertEquals(0.0, embedding(1f, 0f).cosine(embedding()), 1e-6)
        }

        @Test
        @DisplayName("자기 자신과의 유사도는 부동소수 오차가 있어도 1을 넘지 않는다")
        fun selfCosineNeverExceedsOne() {
            val random = Random(20260912)

            repeat(1_000) {
                val values = FloatArray(EmbeddingModel.BGE_M3.dimension) { random.nextFloat() * 2 - 1 }
                val embedding = Embedding.of(EmbeddingModel.BGE_M3, values)

                val similarity = embedding.cosine(embedding)

                assertTrue(similarity <= 1.0, "자기 유사도가 1을 넘었습니다: $similarity")
                assertEquals(1.0, similarity, 1e-9)
            }
        }
    }

    @Nested
    @DisplayName("meanPairCosine()")
    inner class MeanPairCosine {

        @Test
        @DisplayName("단위 벡터 묶음 둘의 평균끼리면 두 묶음 사이 벡터 쌍 코사인의 산술 평균이다")
        fun meanOfPairCosines() {
            val left = listOf(unitEmbedding(1f, 2f, 0f), unitEmbedding(0f, 1f, 1f), unitEmbedding(3f, 0f, 4f))
            val right = listOf(unitEmbedding(1f, 1f, 1f), unitEmbedding(-1f, 0f, 2f))
            val pairCosines = left.flatMap { l -> right.map { r -> l.cosine(r) } }

            val similarity = Embedding.meanOf(left).meanPairCosine(Embedding.meanOf(right))

            assertEquals(6, pairCosines.size)
            assertEquals(pairCosines.average(), similarity, 1e-6)
        }

        @Test
        @DisplayName("내적을 자르거나 정규화하지 않는다")
        fun rawDotProduct() {
            assertEquals(6.0, embedding(2f, 0f).meanPairCosine(embedding(3f, 0f)), 1e-9)
        }
    }

    @Nested
    @DisplayName("meanWith()")
    inner class MeanWith {

        @Test
        @DisplayName("기사 수로 가중한 평균이다")
        fun weightedMean() {
            val mean = embedding(1f, 0f).meanWith(embedding(0f, 1f), 3, 1)

            assertEquals(0.75f, mean.values[0])
            assertEquals(0.25f, mean.values[1])
        }

        @Test
        @DisplayName("가중치가 0 이하이면 거부한다")
        fun rejectNonPositiveWeight() {
            assertFailsWith<IllegalArgumentException> { embedding(1f).meanWith(embedding(1f), 0, 1) }
        }
    }

    @Nested
    @DisplayName("meanOf()")
    inner class MeanOf {

        @Test
        @DisplayName("임베딩들의 산술 평균이다")
        fun arithmeticMean() {
            val mean = Embedding.meanOf(listOf(embedding(1f, 0f), embedding(0f, 1f), embedding(0f, 1f), embedding(1f, 2f)))

            assertEquals(0.5f, mean.values[0])
            assertEquals(1f, mean.values[1])
        }

        @Test
        @DisplayName("하나면 그 임베딩이다")
        fun singleEmbedding() {
            assertEquals(embedding(1f, 2f), Embedding.meanOf(listOf(embedding(1f, 2f))))
        }

        @Test
        @DisplayName("빈 목록은 거부한다")
        fun rejectEmpty() {
            assertFailsWith<IllegalArgumentException> { Embedding.meanOf(emptyList()) }
        }
    }

    @Test
    @DisplayName("같은 모델·같은 값이면 같다")
    fun equality() {
        assertEquals(embedding(1f, 2f), embedding(1f, 2f))
        assertEquals(embedding(1f, 2f).hashCode(), embedding(1f, 2f).hashCode())
        assertNotEquals(embedding(1f, 2f), embedding(2f, 1f))
    }

    @Test
    @DisplayName("문자열 표현에 벡터 값을 쏟지 않는다")
    fun compactToString() {
        assertEquals("Embedding(model=bge-m3, dimension=1024)", embedding(1f).toString())
    }
}

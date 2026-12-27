package me.rgunny.kachi.collector.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * [NewsCollectionConfig]가 properties로 수집 정책을 조립하는지 보는 단위 테스트.
 */
@DisplayName("NewsCollectionConfig")
class NewsCollectionConfigTest {

    @Test
    @DisplayName("properties의 maxAge로 수집 정책을 조립한다")
    fun assemblePolicyFromProperties() {
        val policy = NewsCollectionConfig().collectNewsPolicy(NewsCollectionProperties(maxAge = Duration.ofHours(12)))

        assertEquals(Duration.ofHours(12), policy.maxAge)
    }

    @Test
    @DisplayName("maxAge가 0인 properties로는 수집 정책을 조립할 수 없다")
    fun failToAssemblePolicyWithZeroMaxAge() {
        assertFailsWith<IllegalArgumentException> {
            NewsCollectionConfig().collectNewsPolicy(NewsCollectionProperties(maxAge = Duration.ZERO))
        }
    }
}

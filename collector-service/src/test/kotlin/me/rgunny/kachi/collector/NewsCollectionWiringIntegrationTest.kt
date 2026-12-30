package me.rgunny.kachi.collector

import me.rgunny.kachi.collector.application.service.CollectNewsPolicy
import me.rgunny.kachi.collector.config.NaverNewsProperties
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import java.time.Duration
import kotlin.test.assertEquals

/**
 * 수집 설정이 test 프로파일이 덮지 않는 application.yaml 값으로 조립되는지 보는 테스트.
 */
@ActiveProfiles("test")
@SpringBootTest
@Import(CollectorServiceTestContainersConfig::class)
class NewsCollectionWiringIntegrationTest {

    @Autowired
    private lateinit var policy: CollectNewsPolicy

    @Autowired
    private lateinit var naverNewsProperties: NaverNewsProperties

    @Test
    @DisplayName("수집 정책의 maxAge는 application.yaml 값으로 조립된다")
    fun bindApplicationYamlMaxAge() {
        assertEquals(Duration.ofHours(48), policy.maxAge)
    }

    @Test
    @DisplayName("Naver 제외 언론사 코드는 application.yaml 값이 문자열로 바인딩된다")
    fun bindApplicationYamlExcludedPressCodes() {
        assertEquals(listOf("077", "091"), naverNewsProperties.excludedPressCodes)
    }
}

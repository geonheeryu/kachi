package me.rgunny.kachi.user.adapter.outbound.persistence

import jakarta.persistence.EntityManager
import me.rgunny.kachi.user.adapter.outbound.binding.AesGcmAddressCipher
import me.rgunny.kachi.user.adapter.outbound.persistence.auth.AdminPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.binding.ChannelBindingPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.keyword.KeywordPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.subscription.SubscriptionPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal.KakaoUnlinkRequestPersistenceAdapter
import me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal.WithdrawnUserPersistenceAdapter
import me.rgunny.kachi.user.application.port.outbound.binding.AddressCipherPort
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles

/**
 * Testcontainers MySQL 위에서 persistence adapter를 검증하는 공통 베이스.
 */
@ActiveProfiles("test")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    UserPersistenceAdapter::class,
    AdminPersistenceAdapter::class,
    KeywordPersistenceAdapter::class,
    SubscriptionPersistenceAdapter::class,
    ChannelBindingPersistenceAdapter::class,
    WithdrawnUserPersistenceAdapter::class,
    KakaoUnlinkRequestPersistenceAdapter::class,
    PersistenceAdapterIntegrationTest.CipherTestConfig::class,
    PersistenceAdapterTestContainersConfig::class
)
abstract class PersistenceAdapterIntegrationTest {

    @Autowired
    protected lateinit var entityManager: EntityManager

    /** 영속성 컨텍스트를 비워 다음 조회가 DB를 읽게 하는 함수(unique 위반도 여기서 드러남). */
    protected fun flushAndClear() {
        entityManager.flush()
        entityManager.clear()
    }

    @TestConfiguration(proxyBeanMethods = false)
    class CipherTestConfig {

        /** 바인딩 저장소가 쓸 cipher를 고정 키로 만드는 함수. */
        @Bean
        fun addressCipherPort(): AddressCipherPort {
            return AesGcmAddressCipher(base64Key = "dGVzdC1iaW5kaW5nLWtleS10ZXN0LWJpbmRpbmctMzI=")
        }
    }
}

package me.rgunny.kachi.ai.config

import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.core.io.ClassPathResource
import org.springframework.scheduling.annotation.Scheduled
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * scheduler 스레드 수 설정이 `@Scheduled` 메서드 수를 따르는지 확인하는 테스트.
 */
@DisplayName("scheduler 스레드 수")
class SchedulingPoolSizeTest {

    @Test
    @DisplayName("spring.task.scheduling.pool.size는 main의 @Scheduled 메서드 수와 같다")
    fun poolSizeMatchesScheduledMethods() {
        val scheduledMethods = ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("me.rgunny.kachi.ai")
            .flatMap { it.methods }
            .count { it.isAnnotatedWith(Scheduled::class.java) && JavaModifier.SYNTHETIC !in it.modifiers }
        val properties = YamlPropertiesFactoryBean()
            .apply { setResources(ClassPathResource("application.yaml")) }
            .getObject()
        val poolSize = assertNotNull(assertNotNull(properties).getProperty("spring.task.scheduling.pool.size"))

        assertEquals(scheduledMethods, poolSize.toInt())
    }
}

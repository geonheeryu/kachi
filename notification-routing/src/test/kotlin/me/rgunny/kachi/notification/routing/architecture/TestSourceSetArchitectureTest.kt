package me.rgunny.kachi.notification.routing.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * notification-routing의 `src/test` 클래스가 환경 변수를 읽지 않는지 검증하는 ArchUnit 테스트.
 */
@AnalyzeClasses(
    packages = ["me.rgunny.kachi.notification.routing"],
    importOptions = [ImportOption.OnlyIncludeTests::class, ImportOption.DoNotIncludeJars::class]
)
class TestSourceSetArchitectureTest {

    companion object {

        @ArchTest
        @JvmField
        val test_sources_do_not_read_environment: ArchRule = noClasses()
            .should().callMethod(System::class.java, "getenv", String::class.java)
            .orShould().callMethod(System::class.java, "getenv")
            .because("secret을 읽어 바깥에 닿는 테스트는 src/realTest에 둔다. ./gradlew test는 src/test만 돈다 (docs/테스트전략.md)")
    }
}

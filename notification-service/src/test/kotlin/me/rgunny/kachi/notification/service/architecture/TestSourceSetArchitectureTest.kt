package me.rgunny.kachi.notification.service.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * test 소스셋 클래스의 환경 변수 읽기를 막는 ArchUnit 테스트.
 *
 * `OnlyIncludeTests`는 `build/classes/<언어>/test` 경로의 클래스만 읽으므로 `src/realTest` 출력은 검사하지 않는다.
 */
@AnalyzeClasses(
    packages = ["me.rgunny.kachi.notification.service"],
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

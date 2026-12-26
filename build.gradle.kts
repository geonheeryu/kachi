plugins {
    kotlin("jvm") version "2.2.21" apply false
    kotlin("plugin.spring") version "2.2.21" apply false
    kotlin("plugin.jpa") version "2.2.21" apply false

    id("org.springframework.boot") version "4.0.6" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

description = "kachi - 키워드 기반 뉴스 수집 및 AI 요약 서비스"

allprojects {
    group = "me.rgunny"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    // Spring Boot BOM이 없는 모듈의 JUnit 버전(아래 설정은 JUnit 5.13부터 있음)
    plugins.withId("org.jetbrains.kotlin.jvm") {
        dependencies {
            "testImplementation"(platform("org.junit:junit-bom:6.0.3"))
        }
    }

    // JUnit이 테스트로 받지 않은 @Test(값을 돌려주는 메서드 등)가 있으면 실패
    tasks.withType<Test>().configureEach {
        systemProperty("junit.platform.discovery.issue.severity.critical", "WARNING")
    }
}
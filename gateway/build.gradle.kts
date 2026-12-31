plugins {
    kotlin("jvm")
    kotlin("plugin.spring")

    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

description = "브라우저의 요청을 받아 정해 둔 경로만 서비스로 전달하는 gateway"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:2025.1.6")
    }
}

val webFiles by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    webFiles(project(path = ":web", configuration = "webFiles"))

    // Kotlin
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    // Spring
    implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-session-data-redis")
    implementation("io.micrometer:micrometer-registry-prometheus")

    // Test
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.3.0")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
}

// 화면 파일을 jar에 넣어 API와 같은 출처에서 제공
tasks.processResources {
    from(webFiles) { into("web") }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 테스트의 Redis 컨테이너를 띄우는 스크립트
    inputs.file(rootProject.file("infra/redis/start-with-accounts.sh"))
    // 화면의 주소를 gateway의 경로와 비교하는 테스트의 입력
    inputs.file(rootProject.file("web/src/app/router.tsx"))
}

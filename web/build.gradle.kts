import java.util.concurrent.Callable
import org.gradle.api.tasks.options.Option

plugins {
    base
}

/** `./gradlew test --tests <이름>`이 다른 모듈의 JUnit 시험을 고를 때 화면의 검사를 건너뛰는 묶음 task. */
abstract class WebTest : DefaultTask() {

    @get:Internal
    @get:Option(option = "tests", description = "JUnit 시험의 이름")
    abstract val junitTests: ListProperty<String>
}

description = "사용자의 웹 화면(React, TypeScript)"

val sources = fileTree(projectDir) {
    exclude("node_modules", "dist", "build", "test-results", "playwright-report")
}

// 서비스의 비밀 값을 뺀, npm과 화면의 시험이 읽는 환경변수
val npmEnvironment = System.getenv().filterKeys { name ->
    name.uppercase() in setOf(
        "PATH", "HOME", "USER", "SHELL", "LANG", "LC_ALL", "TZ", "TMPDIR", "CI", "KACHI_WEB_TEST_PORT",
        "HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY", "NODE_EXTRA_CA_CERTS"
    ) || listOf(
        "NPM_CONFIG_", "PLAYWRIGHT_",
        // Node.js 버전 관리자
        "ASDF_", "FNM_", "MISE_", "NODENV_", "NVM_", "VOLTA_", "XDG_"
    ).any { name.uppercase().startsWith(it) }
}

tasks.withType<Exec>().configureEach {
    setEnvironment(npmEnvironment)
}

val installPackages by tasks.registering(Exec::class) {
    description = "lock 파일에 적힌 npm 패키지를 설치한다. 패키지의 설치 스크립트는 실행하지 않는다."
    inputs.files("package.json", "package-lock.json", ".npmrc")
    outputs.file("node_modules/.package-lock.json")
    commandLine("npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund")
}

val bundle by tasks.registering(Exec::class) {
    description = "브라우저가 내려받을 파일을 dist에 만든다."
    group = "build"
    dependsOn(installPackages)
    inputs.files(sources)
    outputs.dir("dist")
    commandLine("npm", "run", "build")
}

// gateway가 받아 가는 화면 파일
val webFiles by configurations.creating {
    isCanBeResolved = false
}

artifacts {
    add(webFiles.name, file("dist")) { builtBy(bundle) }
}

val typeCheck by tasks.registering(Exec::class) {
    description = "TypeScript의 타입을 검사한다."
    group = "verification"
    dependsOn(installPackages)
    inputs.files(sources)
    outputs.upToDateWhen { true }
    commandLine("npm", "run", "typecheck")
}

val lint by tasks.registering(Exec::class) {
    description = "타입 정보로 기다리지 않은 비동기 호출 같은 실수를 찾는다."
    group = "verification"
    dependsOn(installPackages)
    inputs.files(sources)
    outputs.upToDateWhen { true }
    commandLine("npm", "run", "lint")
}

val unitTest by tasks.registering(Exec::class) {
    description = "브라우저가 필요 없는 시험을 돌린다."
    group = "verification"
    dependsOn(installPackages)
    inputs.files(sources)
    outputs.upToDateWhen { true }
    commandLine("npm", "test")
}

val browserTest by tasks.registering(Exec::class) {
    description = "가짜 gateway로 화면을 띄워 설치된 Chrome으로 시험한다."
    group = "verification"
    dependsOn(installPackages)
    inputs.files(sources)
    outputs.upToDateWhen { true }
    commandLine("npm", "run", "e2e")
}

// `./gradlew test`가 서버 코드와 함께 부르는 화면의 검사
tasks.register<WebTest>("test") {
    description = "화면의 빌드, 타입 검사, lint, 시험을 모두 돌린다."
    group = "verification"
    dependsOn(Callable { if (junitTests.get().isEmpty()) listOf(bundle, typeCheck, lint, unitTest, browserTest) else emptyList() })
}

tasks.assemble { dependsOn(bundle) }
tasks.check { dependsOn("test") }
tasks.clean { delete("dist") }

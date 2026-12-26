// src/main/resources/db/migration의 SQL 파일로 jOOQ 코드를 만들어 main 소스에 더하는 스크립트 플러그인.
// 적용하는 모듈은 만들 패키지 이름을 확장 프로퍼티 jooqPackage로 정한다.

val jooqCodegen = configurations.create("jooqCodegen") {
    isCanBeConsumed = false
}

dependencies {
    jooqCodegen(project(":jooq-codegen"))
}

val generateJooq = tasks.register<JavaExec>("generateJooq") {
    description = "Flyway의 SQL 파일을 적용한 MySQL 컨테이너를 읽어 jOOQ 코드를 만든다. Docker가 필요하다."
    group = "build"

    val migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
    val output = layout.buildDirectory.dir("generated/sources/jooq/main/java")
    val packageName = project.extra["jooqPackage"] as String
    inputs.dir(migrations).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)

    classpath = jooqCodegen
    mainClass = "me.rgunny.kachi.jooq.codegen.JooqCodegenMainKt"
    args(migrations.asFile.path, packageName, output.get().asFile.path)
}

extensions.getByType<SourceSetContainer>()["main"].java.srcDir(generateJooq)

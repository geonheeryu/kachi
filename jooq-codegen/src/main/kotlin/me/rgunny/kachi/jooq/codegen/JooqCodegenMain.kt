package me.rgunny.kachi.jooq.codegen

import java.nio.file.Path

/** Gradle의 generateJooq task가 SQL 파일의 디렉터리, 패키지 이름, 만들 위치를 넘겨 실행하는 함수. */
fun main(args: Array<String>) {
    require(args.size == 3) { "usage: <migrations> <package> <output>" }
    val (migrations, packageName, output) = args

    JooqCodeGenerator().generate(Path.of(migrations), packageName, Path.of(output))
}

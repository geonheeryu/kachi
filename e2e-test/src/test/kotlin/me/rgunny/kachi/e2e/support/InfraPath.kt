package me.rgunny.kachi.e2e.support

import java.nio.file.Path

private const val INFRA_DIRECTORY_PROPERTY = "kachi.e2e.infra"

/** 저장소의 `infra/`에 있는 [relative]의 경로를 찾는 함수. */
fun infraPath(relative: String): Path {
    val root = System.getProperty(INFRA_DIRECTORY_PROPERTY)
        ?: error("시스템 프로퍼티 $INFRA_DIRECTORY_PROPERTY 가 없다. `./gradlew :e2e-test:e2eTest`로 실행한다.")
    return Path.of(root).resolve(relative)
}

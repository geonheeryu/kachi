package me.rgunny.kachi.e2e.support

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * 설치된 Chrome으로 `web/cycle/`의 시험 파일을 하나씩 실행하는 실행기.
 *
 * [input]은 시험 파일이 읽는 `KACHI_CYCLE_<이름>` 환경변수가 된다.
 */
class ChromeScript(private val input: Map<String, String>) {
    private val results = Path.of("build/browser").toAbsolutePath()

    /** `web/cycle/<name>.spec.ts`를 끝까지 실행하고, 실패하면 그 출력으로 예외를 던지는 함수. */
    fun run(name: String) {
        Files.createDirectories(results)
        val output = results.resolve("$name.log")
        val process = ProcessBuilder(
            "node_modules/.bin/playwright", "test", "--config", "playwright.cycle.config.ts", "$name.spec.ts"
        )
            .directory(webDirectory().toFile())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .apply {
                val values = input + mapOf("RESULTS" to "$results/$name", "STATE" to "$results/state.json")
                values.forEach { (key, value) -> environment()["KACHI_CYCLE_$key"] = value }
            }
            .start()

        val finished = try {
            process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)
        } finally {
            // 제한 시간을 넘겼거나 대기가 중단됐을 때 남는 Playwright와 Chrome
            (process.descendants().toList() + process.toHandle()).forEach(ProcessHandle::destroyForcibly)
        }
        check(finished && process.exitValue() == 0) { "$name 시험이 실패했다.\n${Files.readString(output)}" }
    }

    private fun webDirectory(): Path {
        return Path.of(checkNotNull(System.getProperty(WEB_DIRECTORY_PROPERTY)) { "시스템 프로퍼티 $WEB_DIRECTORY_PROPERTY 가 없다." })
    }

    private companion object {
        const val WEB_DIRECTORY_PROPERTY = "kachi.e2e.web"
        val TIMEOUT: Duration = Duration.ofMinutes(2)
    }
}

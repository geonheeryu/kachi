package me.rgunny.kachi.notification.worker.support

import java.nio.file.Files
import java.nio.file.Path

/**
 * 실발송 테스트가 vendor secret을 찾는 helper(순서: 환경변수, `.env.local`, `.env`).
 *
 * env 파일은 작업 디렉터리에서 상위로 올라가며 찾으므로 저장소 안 워크트리에서는 원본 checkout의 파일을 읽는다.
 */
object TestSecretEnvironment {

    fun value(name: String): String? {
        return System.getenv(name)
            ?.takeIf { it.isNotBlank() }
            ?: dotenvValue(".env.local", name)
            ?: dotenvValue(".env", name)
    }

    private fun dotenvValue(fileName: String, key: String): String? {
        val path = dotenvPath(fileName) ?: return null

        return Files.readAllLines(path)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line -> dotenvEntry(line) }
            .firstOrNull { (name, value) -> name == key && value.isNotBlank() }
            ?.second
    }

    private fun dotenvPath(fileName: String): Path? {
        var current: Path? = Path.of("").toAbsolutePath()

        while (current != null) {
            val candidate = current.resolve(fileName)
            if (Files.exists(candidate)) {
                return candidate
            }
            current = current.parent
        }

        return null
    }

    private fun dotenvEntry(line: String): Pair<String, String>? {
        val delimiterIndex = line.indexOf('=')
        if (delimiterIndex <= 0) {
            return null
        }

        return line.substring(0, delimiterIndex).trim() to line.substring(delimiterIndex + 1).trim()
    }
}

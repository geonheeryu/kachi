package me.rgunny.kachi.experiments.notificationdbaccess

/**
 * 실험용 MySQL의 접속 정보.
 *
 * `data class`로 바꾸면 `toString`으로 비밀번호가 로그에 나간다.
 */
class DatabaseTarget(
    val host: String,
    val port: Int,
    val database: String,
    val user: String,
    val password: String,
    val rootPassword: String,
) {
    /**
     * Connector/J 접속 URL.
     *
     * `allowPublicKeyRetrieval`은 TLS 없는 `caching_sha2_password` 로그인의 전제다.
     */
    val jdbcUrl: String =
        "jdbc:mysql://$host:$port/$database?sslMode=DISABLED&allowPublicKeyRetrieval=true&tcpNoDelay=true"

    companion object {

        fun fromEnvironment(): DatabaseTarget = DatabaseTarget(
            host = "127.0.0.1",
            port = env("DB_ACCESS_PORT").toInt(),
            database = env("DB_ACCESS_DATABASE"),
            user = env("DB_ACCESS_USER"),
            password = env("DB_ACCESS_PASSWORD"),
            rootPassword = env("DB_ACCESS_ROOT_PASSWORD"),
        )

        private fun env(name: String): String =
            requireNotNull(System.getenv(name)) { "$name is not set. run through scripts/run.sh" }
    }
}

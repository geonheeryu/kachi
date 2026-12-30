package me.rgunny.kachi.e2e.support

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.lifecycle.Startables
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mysql.MySQLContainer
import org.testcontainers.utility.MountableFile
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant

/**
 * 서비스 컨테이너들이 공유하는 인프라 다섯 개(MySQL, Mongo replica set, Redis, Kafka, Qdrant)와 Docker network.
 *
 * 서비스는 network alias(`mysql`·`mongo`·`redis`·`kafka`·`qdrant`)로 붙고, 테스트 JVM은 host에 매핑된 포트로 붙는다.
 * Mongo는 alias를 멤버 host로 replica set을 직접 초기화한다. 로컬 compose(`infra/docker-compose.mongo.yml`)와 같은 모양이다.
 */
class KachiInfrastructure : AutoCloseable {
    val network: Network = Network.newNetwork()

    val mysql: MySQLContainer = MySQLContainer("mysql:8.4")
        .withDatabaseName(MYSQL_DATABASE)
        .withUsername(MYSQL_USER)
        .withPassword(MYSQL_PASSWORD)
        // 로컬 compose와 같은 초기화 스크립트 둘(알림용 데이터베이스와 계정, exporter 계정)
        .withCopyFileToContainer(MountableFile.forHostPath(infraPath("mysql/notification-databases.sh")), DATABASE_SCRIPT_PATH)
        .withCopyFileToContainer(MountableFile.forHostPath(infraPath("mysql/exporter-account.sh")), EXPORTER_SCRIPT_PATH)
        .withEnv("NOTIFICATION_SERVICE_MYSQL_PASSWORD", NOTIFICATION_SERVICE_MYSQL_PASSWORD)
        .withEnv("NOTIFICATION_WORKER_MYSQL_PASSWORD", NOTIFICATION_WORKER_MYSQL_PASSWORD)
        .withEnv("NOTIFICATION_ROUTING_MYSQL_PASSWORD", NOTIFICATION_ROUTING_MYSQL_PASSWORD)
        .withEnv("MYSQL_EXPORTER_PASSWORD", MYSQL_EXPORTER_PASSWORD)
        .withNetwork(network)
        .withNetworkAliases(MYSQL_ALIAS)

    val mongo: GenericContainer<*> = GenericContainer("mongo:7.0")
        .withCommand("mongod", "--replSet", MONGO_REPLICA_SET, "--bind_ip_all")
        .withExposedPorts(MONGO_PORT)
        .withNetwork(network)
        .withNetworkAliases(MONGO_ALIAS)
        .waitingFor(Wait.forListeningPort())

    val redis: GenericContainer<*> = GenericContainer("redis:7.4.12-alpine")
        // 로컬 compose와 같은 기동 스크립트(서비스마다의 계정)
        .withCopyFileToContainer(MountableFile.forHostPath(infraPath("redis/start-with-accounts.sh")), REDIS_SCRIPT_PATH)
        .withCreateContainerCmdModifier { it.withEntrypoint("sh", REDIS_SCRIPT_PATH) }
        .withCommand("redis-server")
        .withEnv("REDIS_PASSWORD", REDIS_PASSWORD)
        .withEnv("REDIS_EXPORTER_PASSWORD", REDIS_EXPORTER_PASSWORD)
        .withEnv("GATEWAY_REDIS_PASSWORD", GATEWAY_REDIS_PASSWORD)
        .withEnv("USER_SERVICE_REDIS_PASSWORD", USER_SERVICE_REDIS_PASSWORD)
        .withEnv("NOTIFICATION_SERVICE_REDIS_PASSWORD", NOTIFICATION_SERVICE_REDIS_PASSWORD)
        .withEnv("NOTIFICATION_WORKER_REDIS_PASSWORD", NOTIFICATION_WORKER_REDIS_PASSWORD)
        // 컨테이너 안의 redis-cli가 읽는 비밀번호
        .withEnv("REDISCLI_AUTH", REDIS_PASSWORD)
        .withExposedPorts(REDIS_PORT)
        .withNetwork(network)
        .withNetworkAliases(REDIS_ALIAS)
        .waitingFor(Wait.forListeningPort())

    val kafka: KafkaContainer = TestKafkaContainer("apache/kafka:3.9.1")
        .withNetwork(network)
        .withNetworkAliases(KAFKA_ALIAS)
        // 컨테이너 안의 서비스가 alias로 붙는 listener. 테스트 JVM은 bootstrapServers(host 매핑)로 붙는다.
        .withListener("$KAFKA_ALIAS:$KAFKA_INTERNAL_PORT")

    // story-service 통합 테스트와 로컬 compose의 이미지
    val qdrant: GenericContainer<*> = GenericContainer("qdrant/qdrant:v1.19.1")
        .withExposedPorts(QDRANT_HTTP_PORT, QDRANT_GRPC_PORT)
        .withNetwork(network)
        .withNetworkAliases(QDRANT_ALIAS)
        .waitingFor(Wait.forHttp("/readyz").forPort(QDRANT_HTTP_PORT).forStatusCode(200))

    fun start() {
        Startables.deepStart(mysql, mongo, redis, kafka, qdrant).join()
        initiateReplicaSet()
    }

    /** 테스트 JVM이 붙는 Mongo URI. replica set 멤버 host가 alias라 host에서는 direct connection으로 붙는다. */
    fun mongoUriFromHost(database: String): String {
        return "mongodb://${mongo.host}:${mongo.getMappedPort(MONGO_PORT)}/$database?directConnection=true"
    }

    fun mongoUriInNetwork(database: String): String {
        return "mongodb://$MONGO_ALIAS:$MONGO_PORT/$database?replicaSet=$MONGO_REPLICA_SET"
    }

    val kafkaBootstrapInNetwork: String = "$KAFKA_ALIAS:$KAFKA_INTERNAL_PORT"

    fun mysqlJdbcUrlInNetwork(database: String): String {
        return "jdbc:mysql://$MYSQL_ALIAS:3306/$database?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul"
    }

    fun mysqlConnection(database: String, user: String, password: String): Connection {
        val port = mysql.getMappedPort(MySQLContainer.MYSQL_PORT)
        return DriverManager.getConnection("jdbc:mysql://${mysql.host}:$port/$database", user, password)
    }

    fun rerunNotificationDatabaseScript(workerPassword: String) {
        val result = mysql.execInContainer(
            "env", "NOTIFICATION_WORKER_MYSQL_PASSWORD=$workerPassword", "bash", DATABASE_SCRIPT_PATH
        )
        check(result.exitCode == 0) { "database script failed. exitCode=${result.exitCode}, stderr=${result.stderr}" }
    }

    /** Redis 키를 컨테이너 안의 redis-cli로 읽는다. 드라이버 의존성 없이 키 존재만 보면 된다. */
    fun redisKeys(pattern: String): List<String> {
        val result = redis.execInContainer("redis-cli", "--scan", "--pattern", pattern)
        return result.stdout.lines().filter { it.isNotBlank() }
    }

    /**
     * 로그인 세션의 access token 만료 시각을 지난 시각으로 바꾸는 함수.
     *
     * 세션의 토큰은 access token, 만료 시각, refresh token을 줄바꿈으로 이은 문자열이다.
     */
    fun expireAccessToken(sessionId: String) {
        val replaced = redis.execInContainer("redis-cli", "EVAL", EXPIRE_ACCESS_TOKEN_SCRIPT, "1", loginSessionKey(sessionId)).stdout.trim()
        check(replaced == "1") { "세션의 만료 시각을 바꾸지 못했다: $replaced" }
    }

    fun hasLoginSession(sessionId: String): Boolean = redisKeys(loginSessionKey(sessionId)).isNotEmpty()

    /** 계정이 그 명령을 실행할 수 있는지 Redis에 묻는 함수(실행할 수 있으면 `OK`, 없으면 까닭). */
    fun redisPermission(account: String, vararg command: String): String {
        return redis.execInContainer("redis-cli", "ACL", "DRYRUN", account, *command).stdout.trim()
    }

    /** 서비스의 계정으로 접속해 명령을 실행한 결과를 읽는 함수. */
    fun redisReply(account: String, password: String, vararg command: String): String {
        val result = redis.execInContainer("redis-cli", "--no-auth-warning", "--user", account, "--pass", password, *command)
        return (result.stdout + result.stderr).trim()
    }

    override fun close() {
        listOf(qdrant, kafka, redis, mongo, mysql).forEach { it.stop() }
        network.close()
    }

    private fun initiateReplicaSet() {
        mongo.execInContainer(
            "mongosh", "--quiet", "--eval",
            "rs.initiate({_id:'$MONGO_REPLICA_SET',members:[{_id:0,host:'$MONGO_ALIAS:$MONGO_PORT'}]})"
        )
        val deadline = Instant.now().plus(Duration.ofSeconds(30))
        while (Instant.now().isBefore(deadline)) {
            val hello = mongo.execInContainer("mongosh", "--quiet", "--eval", "db.hello().isWritablePrimary")
            if (hello.stdout.trim() == "true") return
            Thread.sleep(500)
        }
        error("Mongo replica set did not elect a primary in 30s")
    }

    private fun loginSessionKey(sessionId: String): String = "gateway:session:sessions:$sessionId"

    companion object {
        const val MYSQL_ALIAS = "mysql"
        const val MYSQL_DATABASE = "kachi"
        const val MYSQL_USER = "rgunny"
        const val MYSQL_PASSWORD = "e2e-user-service"
        const val NOTIFICATION_SERVICE_MYSQL_PASSWORD = "e2e-notification-service"
        const val NOTIFICATION_WORKER_MYSQL_PASSWORD = "e2e-notification-worker"
        const val NOTIFICATION_ROUTING_MYSQL_PASSWORD = "e2e-notification-routing"
        const val MYSQL_EXPORTER_PASSWORD = "e2e-mysql-exporter"
        const val MONGO_ALIAS = "mongo"
        const val MONGO_PORT = 27017
        const val MONGO_REPLICA_SET = "rs0"
        const val REDIS_ALIAS = "redis"
        const val REDIS_PORT = 6379
        const val REDIS_PASSWORD = "e2e-redis"
        const val REDIS_EXPORTER_PASSWORD = "e2e-redis-exporter"
        const val GATEWAY_REDIS_PASSWORD = "e2e-gateway-redis"
        const val USER_SERVICE_REDIS_PASSWORD = "e2e-user-service-redis"
        const val NOTIFICATION_SERVICE_REDIS_PASSWORD = "e2e-notification-service-redis"
        const val NOTIFICATION_WORKER_REDIS_PASSWORD = "e2e-notification-worker-redis"
        const val KAFKA_ALIAS = "kafka"
        const val KAFKA_INTERNAL_PORT = 19092
        const val QDRANT_ALIAS = "qdrant"
        const val QDRANT_HTTP_PORT = 6333
        const val QDRANT_GRPC_PORT = 6334

        private const val DATABASE_SCRIPT_PATH = "/docker-entrypoint-initdb.d/notification-databases.sh"
        private const val EXPORTER_SCRIPT_PATH = "/docker-entrypoint-initdb.d/exporter-account.sh"
        private const val REDIS_SCRIPT_PATH = "/usr/local/bin/start-with-accounts.sh"
        private val EXPIRE_ACCESS_TOKEN_SCRIPT = """
            local tokens = redis.call('HGET', KEYS[1], 'sessionAttr:loginTokens')
            local expired, replaced = string.gsub(tokens, '\n[^\n]+\n', '\n1970-01-01T00:00:00Z\n')
            redis.call('HSET', KEYS[1], 'sessionAttr:loginTokens', expired)
            return replaced
        """.trimIndent()
    }
}

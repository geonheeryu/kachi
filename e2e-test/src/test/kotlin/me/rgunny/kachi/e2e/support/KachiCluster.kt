package me.rgunny.kachi.e2e.support

import org.testcontainers.Testcontainers
import org.testcontainers.lifecycle.Startables
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Base64

/**
 * e2e 전체가 공유하는 실행 환경: 인프라 다섯 개, 테스트 JVM 안의 외부 vendor stub 다섯, 서비스 컨테이너 여덟 개.
 */
class KachiCluster private constructor() : AutoCloseable {
    val infrastructure = KachiInfrastructure()
    val news = TestGoogleNewsServer()
    val googleOAuth = TestGoogleOAuthServer()
    val llm = TestLlmServer()
    val teiEmbedding = TestTeiServer(TestTeiRole.EMBEDDING)
    val teiReranker = TestTeiServer(TestTeiRole.RERANKER)
    val serviceTokens = ServiceTokens()
    val adminPassword: String = generateSecret()

    lateinit var userService: KachiServiceContainer
        private set
    lateinit var gateway: KachiServiceContainer
        private set
    lateinit var collector: KachiServiceContainer
        private set
    lateinit var storyService: KachiServiceContainer
        private set
    lateinit var aiService: KachiServiceContainer
        private set
    lateinit var routing: KachiServiceContainer
        private set
    lateinit var notificationService: KachiServiceContainer
        private set
    lateinit var worker: KachiServiceContainer
        private set

    /** 만든 서비스 컨테이너. 기동 도중 실패해도 여기 있는 것만 내린다. */
    private val services = mutableListOf<KachiServiceContainer>()

    fun services(): List<KachiServiceContainer> = services.toList()

    /** 각 서비스 컨테이너 로그의 마지막 [lines]줄을 서비스 이름과 함께 이어 붙인다. */
    fun serviceLogTails(lines: Int): String {
        return services.joinToString("\n\n") { "===== ${it.module} =====\n${it.logTail(lines)}" }
    }

    override fun close() {
        services.asReversed().forEach { it.stop() }
        services.clear()
        listOf(news, googleOAuth, llm, teiEmbedding, teiReranker).forEach { it.close() }
        infrastructure.close()
    }

    private fun start() {
        infrastructure.start()
        Testcontainers.exposeHostPorts(news.port, googleOAuth.port, llm.port, teiEmbedding.port, teiReranker.port)

        val userServiceUrl = KachiServiceContainer.urlInNetwork(USER_SERVICE, USER_SERVICE_PORT)
        gateway = service(
            module = "gateway",
            port = 8088,
            environment = commonEnvironment() + mapOf(
                "GATEWAY_REDIS_PASSWORD" to KachiInfrastructure.GATEWAY_REDIS_PASSWORD,
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_NOTIFICATION_SERVICE_BASE_URL" to KachiServiceContainer.urlInNetwork(NOTIFICATION_SERVICE, NOTIFICATION_SERVICE_PORT),
                "KACHI_SERVICE_TOKEN_GATEWAY" to serviceTokens.gateway,
                // 컨테이너 밖에서 오는 health 확인을 받는 주소
                "MANAGEMENT_SERVER_ADDRESS" to "0.0.0.0"
            ),
            managementPort = 8089
        )
        gateway.start()

        userService = service(
            module = USER_SERVICE,
            port = USER_SERVICE_PORT,
            environment = commonEnvironment() + serviceTokens.userServiceEnvironment() + mapOf(
                "SPRING_DATASOURCE_URL" to infrastructure.mysqlJdbcUrlInNetwork(KachiInfrastructure.MYSQL_DATABASE),
                "SPRING_DATASOURCE_USERNAME" to KachiInfrastructure.MYSQL_USER,
                "MYSQL_PASSWORD" to KachiInfrastructure.MYSQL_PASSWORD,
                "USER_SERVICE_REDIS_PASSWORD" to KachiInfrastructure.USER_SERVICE_REDIS_PASSWORD,
                // 소셜 로그인 뒤에 브라우저를 보내는 주소(user-service가 http로 받는 host는 localhost뿐)
                "KACHI_GATEWAY_PUBLIC_URL" to "http://localhost:${gateway.getMappedPort(gateway.port)}",
                "KACHI_JWT_PRIVATE_KEY" to generatePrivateKey(),
                "KACHI_OAUTH2_COOKIE_SECRET" to generateSecret(),
                // 인가 주소는 브라우저 역할의 테스트 JVM이, 나머지 둘은 컨테이너가 부르는 주소
                "SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_GOOGLE_AUTHORIZATIONURI" to
                    "http://localhost:${googleOAuth.port}${TestGoogleOAuthServer.AUTHORIZE_PATH}",
                "SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_GOOGLE_TOKENURI" to
                    "${hostUrl(googleOAuth.port)}${TestGoogleOAuthServer.TOKEN_PATH}",
                "SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_GOOGLE_USERINFOURI" to
                    "${hostUrl(googleOAuth.port)}${TestGoogleOAuthServer.USER_INFO_PATH}",
                "KACHI_USER_BINDING_KEY" to generateSecret(),
                "KAKAO_ADMIN_KEY" to "e2e-kakao-admin-key",
                "KACHI_ADMIN_LOGIN_ID" to ADMIN_LOGIN_ID,
                "KACHI_ADMIN_PASSWORD" to adminPassword,
                "KACHI_USER_TELEGRAM_BOT_USERNAME" to TELEGRAM_BOT_USERNAME,
                // 관리자의 세 채널 주소(형식만 맞춘 값, 발송은 mock sender)
                "KACHI_ADMIN_SLACK_WEBHOOK_URL" to "${UserServiceClient.SLACK_WEBHOOK_PREFIX}e2e-admin",
                "KACHI_ADMIN_DISCORD_WEBHOOK_URL" to "${UserServiceClient.DISCORD_WEBHOOK_PREFIX}e2e-admin",
                "KACHI_ADMIN_TELEGRAM_CHAT_ID" to ADMIN_TELEGRAM_CHAT_ID
            )
        )
        userService.start()

        collector = service(
            module = "collector-service",
            port = 8082,
            environment = mongoEnvironment(database = "kachi_collector") + mapOf(
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_SERVICE_TOKEN_COLLECTOR" to serviceTokens.collector,
                // 켜 둔 provider는 Google 하나(credential이 없는 provider)
                "KACHI_COLLECTOR_PROVIDERS_GOOGLE_BASEURL" to hostUrl(news.port),
                "KACHI_COLLECTOR_PROVIDERS_NAVER_ENABLED" to "false",
                "KACHI_COLLECTOR_PROVIDERS_FINNHUB_ENABLED" to "false",
                // 수집은 테스트가 운영 API로 일으킨다(스케줄러 실행과의 409 경합 방지)
                "KACHI_COLLECTOR_SCHEDULER_NEWS_ENABLED" to "false",
                "KACHI_COLLECTOR_OUTBOX_RELAY_INITIALDELAY" to RELAY_DELAY,
                "KACHI_COLLECTOR_OUTBOX_RELAY_FIXEDDELAY" to RELAY_DELAY
            )
        )
        storyService = service(
            module = "story-service",
            port = 8087,
            environment = mongoEnvironment(database = "kachi_story") + mapOf(
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_STORY_TEI_EMBEDDING_BASE_URL" to hostUrl(teiEmbedding.port),
                "KACHI_STORY_TEI_RERANKER_BASE_URL" to hostUrl(teiReranker.port),
                "KACHI_STORY_QDRANT_HOST" to KachiInfrastructure.QDRANT_ALIAS,
                "KACHI_STORY_QDRANT_GRPC_PORT" to KachiInfrastructure.QDRANT_GRPC_PORT.toString(),
                "KACHI_STORY_OUTBOX_RELAY_INITIALDELAY" to RELAY_DELAY,
                "KACHI_STORY_OUTBOX_RELAY_FIXEDDELAY" to RELAY_DELAY
            )
        )
        aiService = service(
            module = "ai-service",
            port = 8083,
            environment = mongoEnvironment(database = "kachi_ai") + mapOf(
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_SERVICE_TOKEN_AI" to serviceTokens.ai,
                // local 프로파일의 LLM 후보는 Ollama 하나다. 인증이 없어 키도 없다.
                "KACHI_AI_LLM_PROVIDERS_OLLAMA_BASEURL" to hostUrl(llm.port),
                "KACHI_AI_OUTBOX_RELAY_INITIALDELAY" to RELAY_DELAY,
                "KACHI_AI_OUTBOX_RELAY_FIXEDDELAY" to RELAY_DELAY,
                // 시나리오 밖에서 LLM stub을 부르는 키워드 확장 tick
                "KACHI_AI_SCHEDULER_KEYWORDEXPANSION_ENABLED" to "false",
                // 같은 story의 다음 버전까지 두는 간격(기본 30m)
                "KACHI_AI_STORYSUMMARY_MININTERVAL" to "1s",
                "KACHI_AI_STORYSUMMARY_EXCLUSION_MAXPERROUND" to MAX_EXCLUSIONS_PER_ROUND.toString()
            )
        )
        routing = service(
            module = "notification-routing",
            port = 8086,
            environment = commonEnvironment() + mapOf(
                "SPRING_DATASOURCE_URL" to infrastructure.mysqlJdbcUrlInNetwork(NOTIFICATION_ROUTING_DATABASE),
                "SPRING_DATASOURCE_USERNAME" to NOTIFICATION_ROUTING_MYSQL_USER,
                "SPRING_DATASOURCE_PASSWORD" to KachiInfrastructure.NOTIFICATION_ROUTING_MYSQL_PASSWORD,
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_SERVICE_TOKEN_ROUTING" to serviceTokens.routing
            )
        )
        notificationService = service(
            module = NOTIFICATION_SERVICE,
            port = NOTIFICATION_SERVICE_PORT,
            environment = mongoEnvironment(database = NOTIFICATION_DATABASE) +
                serviceTokens.notificationServiceEnvironment() +
                mapOf(
                    "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                    "NOTIFICATION_SERVICE_REDIS_PASSWORD" to KachiInfrastructure.NOTIFICATION_SERVICE_REDIS_PASSWORD
                )
        )
        worker = service(
            module = "notification-worker",
            port = 8085,
            environment = mongoEnvironment(database = NOTIFICATION_DATABASE) + mapOf(
                "KACHI_USER_SERVICE_BASE_URL" to userServiceUrl,
                "KACHI_SERVICE_TOKEN_WORKER" to serviceTokens.worker,
                "NOTIFICATION_WORKER_REDIS_PASSWORD" to KachiInfrastructure.NOTIFICATION_WORKER_REDIS_PASSWORD,
                // 실 sender를 전부 끄면 mock sender가 모든 채널을 맡는다.
                "KACHI_NOTIFICATION_SENDER_SLACK_ENABLED" to "false",
                "KACHI_NOTIFICATION_SENDER_DISCORD_ENABLED" to "false",
                "KACHI_NOTIFICATION_SENDER_TELEGRAM_ENABLED" to "false",
                "KACHI_NOTIFICATION_TELEGRAM_BOT_TOKEN" to "e2e-unused"
            )
        )
        Startables.deepStart(listOf(collector, storyService, aiService, routing, notificationService, worker)).join()
    }

    private fun service(
        module: String,
        port: Int,
        environment: Map<String, String>,
        managementPort: Int = port
    ): KachiServiceContainer {
        return KachiServiceContainer(module, port, infrastructure.network, environment, managementPort).also { services += it }
    }

    private fun commonEnvironment(): Map<String, String> {
        return mapOf(
            "SPRING_KAFKA_BOOTSTRAP_SERVERS" to infrastructure.kafkaBootstrapInNetwork,
            "SPRING_DATA_REDIS_HOST" to KachiInfrastructure.REDIS_ALIAS,
            "SPRING_DATA_REDIS_PORT" to KachiInfrastructure.REDIS_PORT.toString()
        )
    }

    private fun mongoEnvironment(database: String): Map<String, String> {
        return commonEnvironment() + ("SPRING_MONGODB_URI" to infrastructure.mongoUriInNetwork(database))
    }

    private fun hostUrl(port: Int): String = "http://host.testcontainers.internal:$port"

    private fun generatePrivateKey(): String {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        return Base64.getEncoder().encodeToString(keyPair.private.encoded)
    }

    private fun generateSecret(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getEncoder().encodeToString(bytes)
    }

    companion object {
        const val NOTIFICATION_DATABASE = "kachi_notification"
        const val NOTIFICATION_ROUTING_DATABASE = "kachi_notification_routing"
        const val NOTIFICATION_ROUTING_MYSQL_USER = "kachi_notification_routing"
        const val TELEGRAM_BOT_USERNAME = "kachi_e2e_bot"
        const val ADMIN_LOGIN_ID = "kachi-ops"

        /** 라운드를 여는 기사 셋으로 격리까지 가는 한 라운드의 제외 상한(기본 3). */
        const val MAX_EXCLUSIONS_PER_ROUND = 1
        private const val ADMIN_TELEGRAM_CHAT_ID = "900000001"
        private const val USER_SERVICE = "user-service"
        private const val USER_SERVICE_PORT = 8080
        private const val NOTIFICATION_SERVICE = "notification-service"
        private const val NOTIFICATION_SERVICE_PORT = 8084
        // outbox relay의 initial-delay·fixed-delay(기본 15s·5s)
        private const val RELAY_DELAY = "1s"

        private val instance: Result<KachiCluster> by lazy {
            runCatching {
                val cluster = KachiCluster()
                try {
                    cluster.start()
                } catch (error: Throwable) {
                    cluster.close()
                    throw error
                }
                Runtime.getRuntime().addShutdownHook(Thread(cluster::close))
                cluster
            }
        }

        /**
         * JVM 하나가 공유하는 클러스터.
         *
         * 첫 호출이 띄운다. 기동에 실패했으면 이후 호출도 같은 예외로 실패한다.
         */
        fun shared(): KachiCluster = instance.getOrThrow()
    }
}

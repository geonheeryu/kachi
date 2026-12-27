package me.rgunny.kachi.ai.adapter.outbound.persistence

import me.rgunny.kachi.ai.AiServiceTestContainersConfig
import me.rgunny.kachi.ai.adapter.outbound.persistence.keyword.KeywordExpansionPersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxPersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantinePersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.run.AiRunPersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryArticlePersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryPersistenceAdapter
import me.rgunny.kachi.ai.adapter.outbound.persistence.summary.StorySummaryPersistenceAdapter
import me.rgunny.kachi.ai.config.AiMongoTransactionConfig
import me.rgunny.kachi.ai.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.mongodb.test.autoconfigure.DataMongoTest
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.test.context.ActiveProfiles

@ActiveProfiles("test")
@DataMongoTest
@Import(
    AiRunPersistenceAdapter::class,
    KeywordExpansionPersistenceAdapter::class,
    AiStoryPersistenceAdapter::class,
    AiStoryArticlePersistenceAdapter::class,
    StorySummaryPersistenceAdapter::class,
    StoryQuarantinePersistenceAdapter::class,
    AiOutboxPersistenceAdapter::class,
    AiMongoTransactionConfig::class,
    AiServiceTestContainersConfig::class
)
abstract class PersistenceAdapterIntegrationTest {

    @Autowired
    private lateinit var indexTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun createDeclaredIndexes() {
        MongoIndexes(indexTemplate).createDeclared()
    }
}

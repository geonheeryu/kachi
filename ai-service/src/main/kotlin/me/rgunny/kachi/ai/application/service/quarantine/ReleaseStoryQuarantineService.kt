package me.rgunny.kachi.ai.application.service.quarantine

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotReleasableException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.quarantine.ReleaseStoryQuarantineUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.ReleaseStoryQuarantineCommand
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.ReleaseStoryQuarantineResult
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineSnapshot
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 격리된 story를 다시 요약 대상으로 되돌리는 유스케이스.
 */
@Service
class ReleaseStoryQuarantineService(
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort,
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : ReleaseStoryQuarantineUseCase {

    override suspend fun release(command: ReleaseStoryQuarantineCommand): ReleaseStoryQuarantineResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 해제할 격리를 찾는다.
            val quarantine = storyQuarantinePersistencePort.findLatest(command.storyId)
                ?: throw StoryQuarantineNotFoundException(command.storyId)
            if (!quarantine.isQuarantined) {
                throw StoryQuarantineNotReleasableException(command.storyId, quarantine.status)
            }
            val story = checkNotNull(aiStoryPersistencePort.findByStoryId(command.storyId)) {
                "격리된 story의 상태가 없습니다: ${command.storyId.value}"
            }
            // 두 조회 사이에 격리가 닫히거나 새로 생긴 경우
            if (story.quarantinedAt != quarantine.quarantinedAt) {
                return@repeat
            }

            // 2. 기록을 닫고 story를 요약 대상으로 되돌린다. 경합에서 지면 다시 읽는다.
            val released = quarantine.release(now)
            val saved = storyQuarantinePersistencePort.saveClosed(
                quarantine = released,
                story = story.release(schedule, now),
                expectedStoryVersion = story.version
            )
            if (!saved) {
                return@repeat
            }
            log.info(
                "Story quarantine released: storyId={}, quarantineId={}, reason={}, quarantinedAt={}",
                released.storyId.value,
                released.id.value,
                released.reason,
                released.quarantinedAt
            )

            return ReleaseStoryQuarantineResult(
                quarantine = StoryQuarantineSnapshot.from(released),
                releasedAt = now
            )
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    private companion object {
        val log = LoggerFactory.getLogger(ReleaseStoryQuarantineService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}

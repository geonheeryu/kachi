package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * ai-service가 요약 대상으로 추적하는 story의 상태.
 *
 * 전이마다 [version]이 1씩 커진다(저장의 CAS 기대값).
 */
class AiStory private constructor(
    val storyId: StoryId,
    val keywords: List<AiKeyword>,
    val articleCount: Int,
    /** 반영한 스냅샷의 버전(흡수 사실만 기록한 자리표시는 0). */
    val sourceVersion: Long,
    /** 마지막으로 만든 요약 버전(요약이 없으면 0). */
    val latestVersion: Long,
    val latestVersionAt: Instant?,
    /** 마지막 버전에 실린 키워드(요약이 없으면 빈 목록). */
    val summarizedKeywords: List<AiKeyword>,
    /** 이 story의 기사에 매긴 마지막 일련번호(기사가 없으면 0). */
    val lastSeq: Long,
    /** 요약이 지나간 마지막 일련번호(요약이 없으면 0). */
    val summarizedThroughSeq: Long,
    val pendingCount: Int,
    val oldestPendingAt: Instant?,
    /** 이 story를 요약할 시각(요약할 것이 없으면 null). */
    val summaryDueAt: Instant?,
    /** 진행 중인 요약 라운드(없으면 null). */
    val round: SummaryRound?,
    /** 기사 수가 어긋나 라운드를 다시 연 연속 횟수. */
    val roundRestarts: Int,
    /** 요약에서 제외했고 알리지 않은 기사. */
    val unnotifiedExclusions: List<UUID>,
    /** 격리된 시각(격리 중이 아니면 null). */
    val quarantinedAt: Instant?,
    /** 이 story의 요약을 맡은 워커의 표시(맡은 워커가 없으면 null). */
    val claim: SummaryClaim?,
    /** 이 시각까지 요약을 미룸(미루지 않았으면 null). */
    val retryAfter: Instant?,
    /** 일시 실패로 요약을 미룬 연속 횟수. */
    val retryAttempts: Int,
    /** 이 story를 흡수한 story(흡수되지 않았으면 null). */
    val mergedInto: StoryId?,
    val version: Long,
    val updatedAt: Instant
) {

    /** 다음 요약이 받을 버전 번호. */
    val nextVersion: Long
        get() = latestVersion + 1

    /** 다음 기사가 받을 일련번호. */
    val nextSeq: Long
        get() = lastSeq + 1

    val merged: Boolean
        get() = mergedInto != null

    val quarantined: Boolean
        get() = quarantinedAt != null

    /** 열린 라운드에 묶음을 반영한 초안이 있는지. */
    val drafted: Boolean
        get() = round?.draft != null

    /**
     * 알리지 않은 제외 기사를 지금 알려야 하는지.
     *
     * 라운드도 미요약 기사도 없으면 그 기사를 알릴 다음 라운드가 열리지 않는다.
     */
    val exclusionsDue: Boolean
        get() = round == null && pendingCount == 0 && unnotifiedExclusions.isNotEmpty()

    /**
     * 미요약 기사 하나를 [nextSeq]로 받은 상태를 만드는 함수.
     *
     * [snapshot]이 null이면 이 story의 상태가 실려 있지 않은 이벤트(흡수된 story로 온 기사)다.
     */
    fun accept(
        snapshot: StorySnapshot?,
        attachedAt: Instant,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        requireNotMerged()

        return copy(
            lastSeq = nextSeq,
            pendingCount = pendingCount + 1,
            oldestPendingAt = minOfNullable(oldestPendingAt, attachedAt),
            now = now
        ).reflect(snapshot).hasten(summaryDueAt, schedule, now)
    }

    /**
     * 같은 제목이 이미 있는 기사 하나를 [nextSeq]로 받은 상태를 만드는 함수.
     *
     * 미요약 수와 예정 시각은 바뀌지 않는다.
     * [keywords]는 그 기사의 이벤트가 실어 온 키워드다.
     */
    fun acceptRepeated(keywords: List<AiKeyword>, snapshot: StorySnapshot?, now: Instant): AiStory {
        requireNotMerged()
        require(!addsKeyword(keywords)) { "새 키워드가 붙은 기사는 요약에서 뺄 수 없습니다: ${storyId.value}" }

        return copy(lastSeq = nextSeq, now = now).reflect(snapshot)
    }

    /**
     * 만들었거나 만들 요약 버전에 실리지 않는 키워드가 [keywords]에 있는지 판정하는 함수.
     *
     * 미요약 기사 없이 병합으로 들어온 키워드는 흡수된 story의 버전에 실렸더라도 이 story의 버전에는 없다.
     */
    fun addsKeyword(keywords: List<AiKeyword>): Boolean {
        val covered = if (pendingCount > 0) this.keywords else summarizedKeywords

        return !covered.containsAll(keywords)
    }

    /**
     * [snapshot]의 키워드 가운데 이 story에 붙은 것으로 볼 키워드를 고르는 함수.
     *
     * 이미 반영한 상태보다 앞선 스냅샷에는 분리로 떠난 키워드가 남아 있을 수 있다.
     * [snapshot]은 이 story의 것이어야 한다(버전은 story마다 따로 매긴다).
     */
    fun currentKeywordsOf(snapshot: StorySnapshot): List<AiKeyword> {
        return if (isNewer(snapshot)) snapshot.keywords else snapshot.keywords.filter(keywords::contains)
    }

    /**
     * [snapshot]이 반영한 상태보다 뒤의 상태인지 판정하는 함수.
     */
    fun isNewer(snapshot: StorySnapshot): Boolean = snapshot.sourceVersion > sourceVersion

    /**
     * 워커가 [claim]으로 이 story의 요약을 맡은 상태를 만드는 함수.
     */
    fun claimBy(claim: SummaryClaim, now: Instant): AiStory {
        check(summaryDueAt != null && !summaryDueAt.isAfter(now)) { "요약할 때가 되지 않은 story입니다: ${storyId.value}" }
        check(this.claim == null || this.claim.expired(now)) { "다른 워커가 맡은 story입니다: ${storyId.value}" }

        return copy(claim = claim, now = now)
    }

    /**
     * 맡은 시한을 [expiresAt]으로 늦추고 미룬 횟수를 비운 상태를 만드는 함수.
     *
     * 묶음 하나의 결과를 반영한 전이에 이어 쓰므로 version은 그대로다.
     */
    fun extendClaim(expiresAt: Instant): AiStory {
        val held = checkNotNull(claim) { "맡은 워커가 없는 story입니다: ${storyId.value}" }

        return copy(
            claim = held.copy(expiresAt = expiresAt),
            retryAfter = null,
            retryAttempts = 0,
            version = version,
            now = updatedAt
        )
    }

    /**
     * 일시 실패로 요약을 미루고 맡은 표시를 지운 상태를 만드는 함수.
     */
    fun postpone(policy: SummaryRetryPolicy, now: Instant): AiStory {
        return handBack(
            retryAfter = now.plus(policy.delayAfter(retryAttempts)),
            retryAttempts = retryAttempts + 1,
            now = now
        )
    }

    /**
     * 요약이 남은 채로 맡은 표시를 지우고 먼저 온 다른 story의 뒤로 보낸 상태를 만드는 함수.
     */
    fun yieldClaim(now: Instant): AiStory = handBack(retryAfter = now, retryAttempts = retryAttempts, now = now)

    private fun handBack(retryAfter: Instant, retryAttempts: Int, now: Instant): AiStory {
        return copy(
            summaryDueAt = summaryDueAt?.let { maxOf(it, retryAfter) },
            claim = null,
            retryAfter = retryAfter,
            retryAttempts = retryAttempts,
            now = now
        )
    }

    /**
     * 지금까지 붙은 미요약 기사를 다루는 라운드를 연 상태를 만드는 함수.
     *
     * [stepSize]는 한 묶음에 넣을 기사 수의 상한이다.
     */
    fun openRound(stepSize: Int, now: Instant): AiStory {
        requireNotMerged()
        check(!quarantined) { "격리된 story는 라운드를 열 수 없습니다: ${storyId.value}" }
        check(round == null) { "이미 라운드가 열려 있습니다: ${storyId.value}" }
        check(pendingCount > 0) { "미요약 기사가 없는 story는 라운드를 열 수 없습니다: ${storyId.value}" }

        return copy(
            summaryDueAt = now,
            round = SummaryRound.open(
                afterSeq = summarizedThroughSeq,
                cutSeq = lastSeq,
                stepSize = stepSize,
                now = now
            ),
            now = now
        )
    }

    /**
     * 묶음 하나에 대한 LLM의 판정을 이 story에 쓸 종류로 바꾸는 함수.
     */
    fun stepKindOf(judged: StoryDevelopmentKind): StoryDevelopmentKind {
        val comparable = openedRound().draft != null || latestVersion > 0

        return if (comparable) judged else StoryDevelopmentKind.DEVELOPMENT
    }

    /**
     * 열린 라운드에 묶음 하나를 반영한 상태를 만드는 함수.
     */
    fun applyStep(step: SummaryStep, now: Instant): AiStory {
        require(step.kind == stepKindOf(step.kind)) { "견줄 요약이 없는 첫 묶음은 새 전개여야 합니다: ${step.kind}" }

        return copy(round = openedRound().apply(step), now = now)
    }

    /**
     * 열린 라운드의 다음 묶음 [awaiting]을 분리 응답을 기다리는 기사로 두고 지나간 상태를 만드는 함수.
     *
     * 라운드의 초안은 그대로다.
     * [remaining]은 [awaiting]을 뺀 미요약 기사다.
     */
    fun awaitSplit(awaiting: List<AiStoryArticle>, remaining: PendingArticles, now: Instant): AiStory {
        require(awaiting.isNotEmpty() && awaiting.all { it.storyId == storyId && it.awaitingSplit }) {
            "분리 응답을 기다리는 이 story의 기사가 아닙니다: ${storyId.value}"
        }

        return copy(
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            round = openedRound().skipAwaiting(awaiting.maxOf { it.seq }),
            now = now
        )
    }

    /**
     * 기사 [articleCount]건을 넣은 호출이 실패해 다음 묶음을 줄인 상태를 만드는 함수.
     */
    fun shrinkStep(articleCount: Int, now: Instant): AiStory {
        return copy(round = openedRound().shrink(articleCount), now = now)
    }

    /**
     * 일련번호 [seq]의 기사 한 건만 넣은 호출의 입력 탓 실패를 센 상태를 만드는 함수.
     */
    fun countSingleFailure(seq: Long, now: Instant): AiStory {
        return copy(round = openedRound().countSingleFailure(seq), now = now)
    }

    /**
     * 열린 라운드의 다음 기사 [article]을 요약에서 제외한 상태를 만드는 함수.
     *
     * [remaining]은 [article]을 뺀 미요약 기사다.
     */
    fun excludeArticle(article: AiStoryArticle, remaining: PendingArticles, now: Instant): AiStory {
        require(article.storyId == storyId) { "다른 story의 기사는 제외할 수 없습니다: ${article.newsId}" }
        require(article.status == AiStoryArticleStatus.EXCLUDED) { "제외 기록이 없는 기사입니다: ${article.newsId}" }

        return copy(
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            round = openedRound().skipExcluded(article.seq),
            unnotifiedExclusions = unnotifiedExclusions + article.newsId,
            now = now
        )
    }

    /**
     * 기사 수가 어긋난 라운드를 다시 열 수 있는지(연속 횟수가 상한에 닿지 않았는지) 판정하는 함수.
     */
    fun canRestartRound(policy: SummaryRoundPolicy): Boolean = roundRestarts + 1 < policy.maxConsecutiveRestarts

    /**
     * 초안을 버리고 저장된 미요약 기사 [remaining]으로 라운드를 다시 연 상태를 만드는 함수.
     *
     * 남은 기사가 없으면 맡은 표시와 알리지 않은 제외 기사도 비운다.
     * 비운 제외 기사는 이 상태를 저장하는 쪽이 함께 알린다.
     */
    fun restartRound(remaining: PendingArticles, now: Instant): AiStory {
        val inconsistent = openedRound()
        val discarded = copy(
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            summaryDueAt = null,
            round = null,
            roundRestarts = roundRestarts + 1,
            now = now
        )

        return if (remaining.count == 0) {
            discarded.copy(
                unnotifiedExclusions = emptyList(),
                claim = null,
                retryAfter = null,
                retryAttempts = 0,
                version = discarded.version,
                now = now
            )
        } else {
            discarded.openRound(stepSize = inconsistent.maxStepSize, now = now).copy(version = discarded.version, now = now)
        }
    }

    /**
     * 요약을 멈추고 라운드와 초안을 버린 상태를 만드는 함수.
     *
     * 알리지 않은 제외 기사는 격리 알림이 싣는다.
     * [remaining]은 저장된 미요약 기사다.
     */
    fun quarantine(remaining: PendingArticles, now: Instant): AiStory {
        requireNotMerged()
        check(!quarantined) { "이미 격리된 story입니다: ${storyId.value}" }

        return copy(
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            summaryDueAt = null,
            round = null,
            roundRestarts = 0,
            unnotifiedExclusions = emptyList(),
            quarantinedAt = now,
            claim = null,
            retryAfter = null,
            retryAttempts = 0,
            now = now
        )
    }

    /**
     * 격리를 풀고 예정 시각을 다시 계산한 상태를 만드는 함수.
     */
    fun release(schedule: SummarySchedulePolicy, now: Instant): AiStory {
        requireNotMerged()
        check(quarantined) { "격리되지 않은 story입니다: ${storyId.value}" }

        return copy(quarantinedAt = null, now = now).reschedule(schedule, now)
    }

    /**
     * 열린 라운드에 더 읽을 기사가 없음을 반영한 상태를 만드는 함수.
     *
     * 라운드의 끝이 요약에서 뺀 기사이거나 병합이 비운 번호이면 묶음만으로는 끝에 닿지 못한다.
     */
    fun finishRound(now: Instant): AiStory = copy(round = openedRound().finish(), now = now)

    /**
     * 열린 라운드의 끝으로 워터마크를 옮기고 라운드를 닫은 상태를 만드는 함수.
     *
     * 알리지 않은 제외 기사는 비워지므로 이 상태를 저장하는 쪽이 그 기사를 함께 알린다.
     * [remaining]은 라운드의 끝 뒤에 남은 미요약 기사다.
     */
    fun closeRound(
        remaining: PendingArticles,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        val closing = openedRound()
        check(closing.finished) {
            "범위를 모두 읽지 않은 라운드는 닫을 수 없습니다: cursor=${closing.cursorSeq}, cut=${closing.cutSeq}"
        }
        val versioned = closing.draft != null

        return copy(
            latestVersion = if (versioned) nextVersion else latestVersion,
            latestVersionAt = if (versioned) now else latestVersionAt,
            summarizedKeywords = if (versioned) keywords else summarizedKeywords,
            summarizedThroughSeq = closing.cutSeq,
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            round = null,
            roundRestarts = 0,
            unnotifiedExclusions = emptyList(),
            claim = null,
            retryAfter = null,
            retryAttempts = 0,
            now = now
        ).reschedule(schedule, now)
    }

    /**
     * [target]에 흡수된 상태로 바꾸는 함수.
     *
     * 미요약 기사는 흡수한 쪽이 [absorb]로 받는다.
     * 알리지 않은 제외 기사는 비워지므로 이 상태를 저장하는 쪽이 그 기사를 함께 알린다.
     */
    fun mergeInto(target: StoryId, now: Instant): AiStory {
        check(!merged) { "이미 흡수된 story입니다: ${storyId.value}" }
        require(target != storyId) { "story는 자신에게 흡수될 수 없습니다: ${storyId.value}" }

        return copy(
            pendingCount = 0,
            oldestPendingAt = null,
            summaryDueAt = null,
            round = null,
            roundRestarts = 0,
            unnotifiedExclusions = emptyList(),
            quarantinedAt = null,
            claim = null,
            retryAfter = null,
            retryAttempts = 0,
            mergedInto = target,
            now = now
        )
    }

    /**
     * [absorbed]의 워터마크 위 기사와 분리 응답을 기다리는 기사 [splitPendingCount]건을 이어지는 일련번호로 받은 상태를 만드는 함수.
     *
     * [snapshot]이 null이면 이 story의 상태가 실려 있지 않은 이벤트(이 story를 흡수 체인으로 찾은 병합)다.
     */
    fun absorb(
        absorbed: AiStory,
        splitPendingCount: Int,
        snapshot: StorySnapshot?,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        requireNotMerged()

        return copy(
            lastSeq = lastSeqAfterPendingOf(absorbed) + splitPendingCount,
            pendingCount = pendingCount + absorbed.pendingCount,
            oldestPendingAt = absorbed.oldestPendingAt?.let { minOfNullable(oldestPendingAt, it) } ?: oldestPendingAt,
            now = now
        ).reflect(snapshot).hasten(summaryDueAt, schedule, now)
    }

    /**
     * [absorbed]에서 옮겨 오는 기사의 일련번호에 더할 값을 구하는 함수.
     */
    fun seqOffsetOf(absorbed: AiStory): Long = lastSeq - absorbed.summarizedThroughSeq

    /**
     * [absorbed]의 워터마크 위 기사를 받은 뒤의 마지막 일련번호를 구하는 함수.
     *
     * 분리 응답을 기다리는 기사의 새 번호는 이 값의 다음부터다.
     */
    fun lastSeqAfterPendingOf(absorbed: AiStory): Long = absorbed.lastSeq + seqOffsetOf(absorbed)

    /**
     * 기사 [leaving]이 다른 story로 떠난 상태를 만드는 함수.
     *
     * 열린 라운드가 이미 읽은 기사가 떠나면 초안을 버리고 라운드를 닫는다.
     * 분리 응답을 기다리던 기사는 초안에 실린 적이 없다.
     * [leaving]은 떠나기 전의 사본이고 [remaining]은 [leaving]을 뺀 미요약 기사다.
     */
    fun moveOut(
        leaving: List<AiStoryArticle>,
        remaining: PendingArticles,
        snapshot: StorySnapshot?,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        requireNotMerged()
        require(leaving.all { it.storyId == storyId }) { "이 story의 기사만 떠날 수 있습니다: ${storyId.value}" }
        val draftStale = round != null && leaving.any { !it.awaitingSplit && it.seq <= round.cursorSeq }
        val leavingIds = leaving.map { it.newsId }.toSet()

        return copy(
            pendingCount = remaining.count,
            oldestPendingAt = remaining.oldestAttachedAt,
            round = if (draftStale) null else round,
            unnotifiedExclusions = unnotifiedExclusions - leavingIds,
            now = now
        ).reflect(snapshot).hasten(summaryDueAt, schedule, now)
    }

    /**
     * 분리나 분리 거절로 들어온 기사 [arriving]을 받은 상태를 만드는 함수.
     *
     * [arriving]은 [nextSeq]부터 이어지는 일련번호를 받은 사본이다.
     * [unnotified]는 그 가운데 앞 story가 알리지 않은 제외 기사다.
     */
    fun moveIn(
        arriving: List<AiStoryArticle>,
        unnotified: List<UUID>,
        snapshot: StorySnapshot?,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        requireNotMerged()
        require(arriving.all { it.storyId == storyId }) { "이 story로 옮긴 기사만 받을 수 있습니다: ${storyId.value}" }
        require(arriving.map { it.seq } == List(arriving.size) { nextSeq + it }) {
            "받는 기사의 일련번호가 이어지지 않습니다: lastSeq=$lastSeq"
        }
        val pending = arriving.filter { it.status == AiStoryArticleStatus.ACTIVE }

        return copy(
            lastSeq = lastSeq + arriving.size,
            pendingCount = pendingCount + pending.size,
            oldestPendingAt = pending.fold(oldestPendingAt) { oldest, article -> minOfNullable(oldest, article.attachedAt) },
            unnotifiedExclusions = unnotifiedExclusions + unnotified,
            now = now
        ).reflect(snapshot).hasten(summaryDueAt, schedule, now)
    }

    /**
     * 관리자가 미요약 기사 [excluding]을 요약에서 뺀 상태를 만드는 함수.
     *
     * 열린 라운드가 이미 읽은 기사면 초안을 버리고 라운드를 닫는다.
     * [excluding]은 빼기 전의 사본이고 [remaining]은 [excluding]을 뺀 미요약 기사다.
     */
    fun excludeManually(
        excluding: AiStoryArticle,
        remaining: PendingArticles,
        schedule: SummarySchedulePolicy,
        now: Instant
    ): AiStory {
        require(isPending(excluding)) { "요약을 기다리는 기사만 뺄 수 있습니다: ${excluding.newsId}" }

        return moveOut(leaving = listOf(excluding), remaining = remaining, snapshot = null, schedule = schedule, now = now)
    }

    /**
     * 제외했던 기사 [restored]를 다시 미요약 기사로 받은 상태를 만드는 함수.
     *
     * [restored]는 [nextSeq]를 받은 사본이다.
     */
    fun restoreArticle(restored: AiStoryArticle, schedule: SummarySchedulePolicy, now: Instant): AiStory {
        return copy(unnotifiedExclusions = unnotifiedExclusions - restored.newsId, version = version, now = now)
            .moveIn(arriving = listOf(restored), unnotified = emptyList(), snapshot = null, schedule = schedule, now = now)
    }

    /**
     * 기사 [article]이 이 story에서 요약을 기다리는지 판정하는 함수.
     */
    fun isPending(article: AiStoryArticle): Boolean {
        return article.storyId == storyId &&
            article.status == AiStoryArticleStatus.ACTIVE &&
            article.seq > summarizedThroughSeq
    }

    /**
     * 알리지 않은 제외 기사를 비운 상태를 만드는 함수.
     *
     * 이 상태를 저장하는 쪽이 그 기사를 함께 알린다.
     */
    fun clearExclusions(): AiStory = copy(unnotifiedExclusions = emptyList(), version = version, now = updatedAt)

    /**
     * 더 높은 버전의 스냅샷만 키워드와 기사 수에 반영하는 함수.
     */
    private fun reflect(snapshot: StorySnapshot?): AiStory {
        if (snapshot == null || !isNewer(snapshot)) {
            return this
        }

        return copy(
            keywords = snapshot.keywords.distinct(),
            articleCount = snapshot.articleCount,
            sourceVersion = snapshot.sourceVersion,
            version = version,
            now = updatedAt
        )
    }

    /**
     * 예정 시각을 다시 계산하되 [current]보다 늦추지 않는 함수.
     */
    private fun hasten(current: Instant?, schedule: SummarySchedulePolicy, now: Instant): AiStory {
        if (round != null) {
            return this
        }
        val due = dueAt(schedule, now)
        val earliest = if (due != null && current != null) minOf(current, due) else due

        return copy(summaryDueAt = earliest, version = version, now = updatedAt)
    }

    private fun reschedule(schedule: SummarySchedulePolicy, now: Instant): AiStory {
        return copy(summaryDueAt = dueAt(schedule, now), version = version, now = updatedAt)
    }

    private fun dueAt(schedule: SummarySchedulePolicy, now: Instant): Instant? {
        if (quarantined) {
            return null
        }

        val due = schedule.dueAt(
            pendingCount = pendingCount,
            oldestPendingAt = oldestPendingAt,
            latestVersionAt = latestVersionAt,
            now = now
        )

        return if (due != null && retryAfter != null) maxOf(due, retryAfter) else due
    }

    private fun openedRound(): SummaryRound {
        return checkNotNull(round) { "열린 라운드가 없습니다: ${storyId.value}" }
    }

    private fun requireNotMerged() {
        check(!merged) { "흡수된 story의 상태는 바꿀 수 없습니다: ${storyId.value}" }
    }

    private fun copy(
        keywords: List<AiKeyword> = this.keywords,
        articleCount: Int = this.articleCount,
        sourceVersion: Long = this.sourceVersion,
        latestVersion: Long = this.latestVersion,
        latestVersionAt: Instant? = this.latestVersionAt,
        summarizedKeywords: List<AiKeyword> = this.summarizedKeywords,
        lastSeq: Long = this.lastSeq,
        summarizedThroughSeq: Long = this.summarizedThroughSeq,
        pendingCount: Int = this.pendingCount,
        oldestPendingAt: Instant? = this.oldestPendingAt,
        summaryDueAt: Instant? = this.summaryDueAt,
        round: SummaryRound? = this.round,
        roundRestarts: Int = this.roundRestarts,
        unnotifiedExclusions: List<UUID> = this.unnotifiedExclusions,
        quarantinedAt: Instant? = this.quarantinedAt,
        claim: SummaryClaim? = this.claim,
        retryAfter: Instant? = this.retryAfter,
        retryAttempts: Int = this.retryAttempts,
        mergedInto: StoryId? = this.mergedInto,
        version: Long = this.version + 1,
        now: Instant
    ): AiStory {
        return AiStory(
            storyId = storyId,
            keywords = keywords,
            articleCount = articleCount,
            sourceVersion = sourceVersion,
            latestVersion = latestVersion,
            latestVersionAt = latestVersionAt,
            summarizedKeywords = summarizedKeywords,
            lastSeq = lastSeq,
            summarizedThroughSeq = summarizedThroughSeq,
            pendingCount = pendingCount,
            oldestPendingAt = oldestPendingAt,
            summaryDueAt = summaryDueAt,
            round = round,
            roundRestarts = roundRestarts,
            unnotifiedExclusions = unnotifiedExclusions,
            quarantinedAt = quarantinedAt,
            claim = claim,
            retryAfter = retryAfter,
            retryAttempts = retryAttempts,
            mergedInto = mergedInto,
            version = version,
            updatedAt = now
        )
    }

    companion object {

        /**
         * 기사가 없는 story를 여는 함수.
         */
        fun open(storyId: StoryId, snapshot: StorySnapshot, now: Instant): AiStory {
            return AiStory(
                storyId = storyId,
                keywords = snapshot.keywords.distinct(),
                articleCount = snapshot.articleCount,
                sourceVersion = snapshot.sourceVersion,
                latestVersion = 0,
                latestVersionAt = null,
                summarizedKeywords = emptyList(),
                lastSeq = 0,
                summarizedThroughSeq = 0,
                pendingCount = 0,
                oldestPendingAt = null,
                summaryDueAt = null,
                round = null,
                roundRestarts = 0,
                unnotifiedExclusions = emptyList(),
                quarantinedAt = null,
                claim = null,
                retryAfter = null,
                retryAttempts = 0,
                mergedInto = null,
                version = 1,
                updatedAt = now
            )
        }

        /**
         * 기사 사본 없이 흡수 사실만 기록한 자리표시를 만드는 함수.
         *
         * attached 이벤트가 병합 이벤트보다 늦게 도착할 때 쓴다.
         */
        fun trackMerged(
            storyId: StoryId,
            mergedInto: StoryId,
            now: Instant
        ): AiStory {
            require(mergedInto != storyId) { "story는 자신에게 흡수될 수 없습니다: ${storyId.value}" }

            return AiStory(
                storyId = storyId,
                keywords = emptyList(),
                articleCount = 0,
                sourceVersion = 0,
                latestVersion = 0,
                latestVersionAt = null,
                summarizedKeywords = emptyList(),
                lastSeq = 0,
                summarizedThroughSeq = 0,
                pendingCount = 0,
                oldestPendingAt = null,
                summaryDueAt = null,
                round = null,
                roundRestarts = 0,
                unnotifiedExclusions = emptyList(),
                quarantinedAt = null,
                claim = null,
                retryAfter = null,
                retryAttempts = 0,
                mergedInto = mergedInto,
                version = 1,
                updatedAt = now
            )
        }

        fun restore(
            storyId: StoryId,
            keywords: List<AiKeyword>,
            articleCount: Int,
            sourceVersion: Long,
            latestVersion: Long,
            latestVersionAt: Instant?,
            summarizedKeywords: List<AiKeyword>,
            lastSeq: Long,
            summarizedThroughSeq: Long,
            pendingCount: Int,
            oldestPendingAt: Instant?,
            summaryDueAt: Instant?,
            round: SummaryRound?,
            roundRestarts: Int,
            unnotifiedExclusions: List<UUID>,
            quarantinedAt: Instant?,
            claim: SummaryClaim?,
            retryAfter: Instant?,
            retryAttempts: Int,
            mergedInto: StoryId?,
            version: Long,
            updatedAt: Instant
        ): AiStory {
            return AiStory(
                storyId = storyId,
                keywords = keywords,
                articleCount = articleCount,
                sourceVersion = sourceVersion,
                latestVersion = latestVersion,
                latestVersionAt = latestVersionAt,
                summarizedKeywords = summarizedKeywords,
                lastSeq = lastSeq,
                summarizedThroughSeq = summarizedThroughSeq,
                pendingCount = pendingCount,
                oldestPendingAt = oldestPendingAt,
                summaryDueAt = summaryDueAt,
                round = round,
                roundRestarts = roundRestarts,
                unnotifiedExclusions = unnotifiedExclusions,
                quarantinedAt = quarantinedAt,
                claim = claim,
                retryAfter = retryAfter,
                retryAttempts = retryAttempts,
                mergedInto = mergedInto,
                version = version,
                updatedAt = updatedAt
            )
        }

        private fun minOfNullable(current: Instant?, candidate: Instant): Instant {
            return if (current == null || candidate.isBefore(current)) candidate else current
        }
    }
}

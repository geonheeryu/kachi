# AI 컨텍스트 도메인 모델

ai-service의 도메인 모델이다. story-service의 이벤트를 받아 story 사본을 기록하고, 키워드를 확장한다.
요약할 수 없는 기사는 제외하고, 한 라운드에서 거듭 실패하는 story는 격리해 요약을 멈춘다.
공통 관례는 [도메인모델.md](도메인모델.md)를 따른다.

## 격리

### story 격리(StoryQuarantine)

_Aggregate Root_

story를 한 번 격리한 기록이다. 요약 대상에서 빠졌는지는 [story 사본](#story-사본aistory)의 `quarantinedAt`이 갖는다.

#### 속성(Attributes)

- `id`: `StoryQuarantineId` 격리 기록 식별자
- `storyId`: `StoryId` 격리한 story
- `reason`: `StoryQuarantineReason` 격리한 사유
- `articleNewsId`: 격리를 일으킨 기사 (기사 한 건으로 좁혀지지 않으면 null)
- `attempts`: `List<LlmAttempt>` 격리를 일으킨 호출의 모델 후보별 시도
- `excludedNewsIds`: 격리 전에 제외했고 알리지 않은 기사
- `status`: `StoryQuarantineStatus`
- `quarantinedAt` / `closedAt`: 격리한 시각과 격리가 끝난 시각 (격리 중이면 null)

#### 행위(Behaviors)

- `static ofInputFailure(...)`: 기사 하나의 입력 탓 실패로 격리한 기록을 만든다
- `static ofInconsistentRound(...)`: 라운드의 기사 수가 거듭 어긋나 격리한 기록을 만든다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `release(now)`: 관리자의 해제로 기록을 닫는다
- `closeByMerge(now)`: story가 흡수되어 기록을 닫는다

#### 규칙(Rules)

- 격리할 때마다 새 기록을 만든다. 닫힌 기록은 다시 열지 않는다.
- 격리와 해제는 기록과 story를 한 트랜잭션에서 바꾼다. 격리는 `STORY_QUARANTINED` 이벤트도 함께 기록한다.
- 격리된 기록만 해제할 수 있다. 자동 해제는 두지 않는다.

### story 격리 기록 식별자(StoryQuarantineId) · 상태(StoryQuarantineStatus) · 사유(StoryQuarantineReason)

- `StoryQuarantineId`: _Value Object_. 격리 기록 식별 UUID, `newId()` / `of()`
- `StoryQuarantineStatus`: _Enum_. `QUARANTINED`(격리 중), `RELEASED`(관리자가 해제), `MERGED`(다른 story에 흡수됨)
- `StoryQuarantineReason`: _Enum_
  - `REPEATED_INPUT_FAILURE`: 한 라운드의 제외 상한에 닿은 뒤 입력 탓 실패가 또 나왔다
  - `ROUND_INCONSISTENT`: 초안에 반영한 기사 수와 저장된 기사 수가 연속으로 어긋났다

## story 사본 애그리거트

story의 정본은 story-service이고 기사 사실의 정본은 collector다.
ai-service는 `story.article.attached`·`story.merged`·`story.split`·`story.split-rejected`가 실어 온 값으로 사본을 만들고 고치며, 요약은 이 사본만 읽는다.

### story 사본(AiStory)

_Aggregate Root_

ai-service가 요약 대상으로 추적하는 story의 상태다. 요약 시점을 판정하는 데 필요한 값만 갖는다.

#### 속성(Attributes)

- `storyId`: `StoryId` story-service가 매긴 식별자
- `keywords`: `List<AiKeyword>` / `articleCount`: 반영한 스냅샷의 키워드와 기사 수
- `sourceVersion`: 반영한 스냅샷의 버전 (자리표시는 0)
- `latestVersion`: 마지막으로 만든 요약 버전 (요약이 없으면 0) / `latestVersionAt`: 그 시각
- `summarizedKeywords`: 마지막 버전에 실린 키워드 (요약이 없으면 빈 목록)
- `lastSeq`: 기사에 매긴 마지막 일련번호 / `summarizedThroughSeq`: 요약이 지나간 마지막 일련번호(워터마크)
- `pendingCount`: 미요약 기사 수 / `oldestPendingAt`: 가장 오래된 미요약 기사의 `attachedAt`
- `summaryDueAt`: 이 story를 요약할 시각 (요약할 것이 없으면 null)
- `round`: `SummaryRound?` 진행 중인 요약 라운드 (없으면 null)
- `roundRestarts`: 기사 수가 어긋나 라운드를 다시 연 연속 횟수
- `unnotifiedExclusions`: 제외했고 알리지 않은 기사의 `newsId`
- `quarantinedAt`: 격리된 시각 (격리 중이 아니면 null)
- `claim`: `SummaryClaim?` 요약을 맡은 워커의 표시 (맡은 워커가 없으면 null)
- `retryAfter` / `retryAttempts`: 맡았던 워커가 내려놓으며 정한 다음 시각과 일시 실패로 미룬 연속 횟수 (미룬 적이 없으면 null과 0)
- `mergedInto`: `StoryId?` 이 story를 흡수한 story (흡수되지 않았으면 null)
- `version`: 저장 CAS의 기대값. 전이마다 1씩 커진다
- `updatedAt`: 갱신 시각
- 파생: `nextVersion`(`latestVersion + 1`), `nextSeq`(`lastSeq + 1`), `merged`, `quarantined`, `drafted`(열린 라운드에 초안이 있는지), `exclusionsDue`(라운드도 미요약 기사도 없는데 알리지 않은 제외 기사가 남았는지)

#### 행위(Behaviors)

- `static open(storyId, snapshot, now)`: 기사가 없는 story를 연다
- `static trackMerged(storyId, mergedInto, now)`: 기사 사본 없이 흡수 사실만 기록하는 자리표시를 만든다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `accept(snapshot, attachedAt, schedule, now)`: 미요약 기사 하나를 `nextSeq`로 받는다
- `acceptRepeated(keywords, snapshot, now)`: 같은 제목이 이미 있는 기사 하나를 `nextSeq`로 받는다. 미요약 수와 예정 시각은 그대로다
- `addsKeyword(keywords)`: 만들었거나 만들 요약 버전에 실리지 않는 키워드가 있는지 판정한다
- `isNewer(snapshot)` / `currentKeywordsOf(snapshot)`: 스냅샷이 반영한 상태보다 뒤인지 답하고, 스냅샷의 키워드에서 분리로 떠난 키워드를 뺀다
- `claimBy(claim, now)`: 워커가 요약을 맡는다. 예정 시각이 되지 않았거나 다른 워커의 시한이 남았으면 거부한다
- `extendClaim(expiresAt)`: 맡은 시한을 늦추고 미룬 횟수를 비운다. 묶음 하나의 전이에 이어 쓰므로 `version`은 그대로다
- `postpone(policy, now)`: 일시 실패로 요약을 미루고 맡은 표시를 지운다
- `yieldClaim(now)`: 요약이 남은 채로 맡은 표시를 지우고 먼저 온 다른 story의 뒤로 보낸다
- `openRound(stepSize, now)`: 지금까지 붙은 미요약 기사를 다루는 라운드를 연다. 예정 시각은 연 시각이 된다
- `stepKindOf(judged)`: LLM의 판정을 묶음의 전개 종류로 바꾼다
- `applyStep(step, now)`: 열린 라운드에 묶음 하나를 반영한다
- `awaitSplit(awaiting, remaining, now)`: 라운드의 다음 묶음을 분리 응답을 기다리는 기사로 두고 지나간다. 초안은 그대로다
- `shrinkStep(articleCount, now)`: 실패한 묶음의 절반으로 다음 묶음을 줄인다
- `countSingleFailure(seq, now)`: 기사 한 건만 넣은 호출의 입력 탓 실패를 그 기사의 것으로 센다
- `excludeArticle(article, remaining, now)`: 라운드의 다음 기사를 요약에서 제외하고 알릴 목록에 더한다
- `finishRound(now)`: 라운드에 더 읽을 기사가 없음을 반영한다
- `canRestartRound(policy)` / `restartRound(remaining, now)`: 기사 수가 어긋난 라운드를 다시 열 수 있는지 답하고, 초안을 버리고 다시 연다
- `closeRound(remaining, schedule, now)`: 라운드의 끝으로 워터마크를 옮기고 라운드를 닫는다. 초안이 있으면 버전이 하나 오른다
- `excludeManually(excluding, remaining, schedule, now)`: 관리자가 뺀 미요약 기사를 반영한다. 라운드가 이미 읽은 기사면 초안을 버린다
- `restoreArticle(restored, schedule, now)`: 제외했던 기사를 `nextSeq`의 미요약으로 다시 받고 알릴 목록에서 뺀다
- `isPending(article)`: 기사가 이 story에서 요약을 기다리는지 답한다
- `quarantine(remaining, now)`: 라운드와 초안을 버리고 요약을 멈춘다. 미요약 수는 저장된 기사로 다시 맞춘다
- `release(schedule, now)`: 격리를 풀고 예정 시각을 다시 계산한다
- `mergeInto(target, now)`: 이 story가 `target`에 흡수된 것으로 표시한다
- `absorb(absorbed, splitPendingCount, snapshot, schedule, now)`: 흡수된 story의 워터마크 위 기사와 분리 응답을 기다리는 기사를 이어지는 일련번호로 넘겨받는다
- `seqOffsetOf(absorbed)` / `lastSeqAfterPendingOf(absorbed)`: 흡수된 story에서 옮겨 오는 기사의 일련번호에 더할 값과, 그 기사를 받은 뒤의 마지막 일련번호를 답한다
- `moveOut(leaving, remaining, snapshot, schedule, now)`: 기사가 다른 story로 떠난 것을 반영한다
- `moveIn(arriving, unnotified, snapshot, schedule, now)`: 분리나 분리 거절로 들어온 기사를 `nextSeq`부터 받는다
- `clearExclusions()`: 알리지 않은 제외 기사를 비운다

#### 규칙(Rules)

- 기사의 일련번호는 story마다 1부터 1씩 커진다. 저장소 unique index가 같은 번호를 두 번 쓰지 못하게 한다.
- 미요약 기사는 일련번호가 워터마크보다 크고 상태가 `ACTIVE`인 기사다.
- 키워드와 기사 수는 스냅샷의 버전이 `sourceVersion`보다 높을 때만 그 스냅샷으로 바뀐다.
- 흡수된 story로 온 이벤트의 스냅샷은 흡수한 story에 반영하지 않는다.
- 기사 기록과 병합은 `summaryDueAt`을 앞당기기만 하고, 라운드가 열려 있으면 바꾸지 않는다. 라운드를 닫으면 새로 계산한다.
- 병합으로 옮긴 기사의 일련번호는 `흡수한 story의 lastSeq + (옛 일련번호 - 흡수된 story의 워터마크)`다. 분리 응답을 기다리는 기사는 그 뒤 번호를 이어 받는다.
- 분리로 옮긴 기사와 분리가 거절된 기사는 받는 story의 `nextSeq`부터 옛 순서대로 번호를 받는다.
- 라운드가 이미 읽은 기사가 떠나면 초안을 버리고 라운드를 닫는다. 분리 응답을 기다리던 기사는 초안에 실린 적이 없어 라운드를 그대로 둔다.
- `retryAfter`가 있으면 예정 시각은 정책이 답한 시각과 `retryAfter` 가운데 늦은 쪽이다. 미룬 사이에 붙은 기사가 재시도를 앞당기지 않는다.
- 라운드를 닫거나, 격리하거나, 흡수되거나, 남은 기사가 없어 라운드를 다시 열지 않으면 맡은 표시와 재시도를 비운다.
- 흡수된 story는 기사를 받지 않고 다른 story를 흡수하지도 않는다.
- story는 자신에게 흡수될 수 없다.
- 새 키워드가 붙은 기사는 요약에서 뺄 수 없다.
- 새 키워드는 story에 없던 키워드와, 병합으로 들어왔으나 아직 이 story의 버전에 실리지 않은 키워드다. 미요약 기사가 있으면 다음 버전이 story의 키워드를 모두 싣는다.
- 라운드는 story마다 하나이고 미요약 기사가 있을 때만 연다.
- 라운드는 `cursorSeq`가 `cutSeq`에 닿았을 때만 닫는다. 라운드의 끝이 요약에서 뺀 기사이거나 병합이 비운 번호이면 `finishRound`로 끝에 닿는다.
- 워터마크는 라운드를 닫을 때만 옮긴다. 초안에 반영한 기사가 없는 라운드는 버전 없이 닫는다.
- 견줄 초안도 직전 버전도 없는 묶음은 LLM의 판정과 무관하게 `DEVELOPMENT`다.
- 입력 탓 실패는 묶음을 줄이고, 기사 한 건이 연속으로 실패하면 그 기사를 제외하며, 한 라운드의 제외 상한에 닿은 뒤 또 실패하면 story를 격리한다.
- 관리자가 뺀 기사는 알릴 목록에 넣지 않는다.
- 라운드를 닫으면 알릴 목록과 재시작 횟수가 비워진다. 남은 기사가 없어 라운드를 다시 열지 않을 때도 알릴 목록이 비워진다.
- 알릴 목록을 비운 상태를 저장하는 쪽이 제외 알림을 함께 기록한다. 라운드를 닫은 알림의 번호는 `cutSeq`이고, 라운드 밖에서 낸 알림의 번호는 `lastSeq`다.
- 흡수되거나 `exclusionsDue`가 된 story는 알릴 다음 라운드가 없으므로 그 전이를 저장할 때 바로 알린다.
- 격리된 story도 기사를 받지만 예정 시각이 없고 라운드를 열 수 없다.
- 흡수된 story의 라운드와 격리는 버리고, 흡수한 story의 라운드는 그대로 둔다. 옮겨 온 기사의 번호는 라운드의 끝보다 크다.
- 남은 미요약이 0일 때만 `oldestPendingAt`이 null이다.
- 자리표시는 키워드가 비어 있고 기사 수와 미요약 수가 0이다. `story.merged`가 흡수된 story의 기사보다 먼저 온 경우에 만든다.

### 요약 라운드(SummaryRound)

_Value Object_

story의 미요약 기사를 묶음으로 나눠 요약 버전 하나를 만드는 작업의 진행 상태다. story document 안에 저장해, 도중에 멈춰도 읽은 자리부터 잇는다.

- `openedAt`: 연 시각
- `cutSeq` / `cursorSeq`: 이 라운드가 다루는 마지막 일련번호와 읽기를 마친 마지막 일련번호
- `maxStepSize` / `stepSize`: 묶음에 넣을 기사 수의 처음 상한과 다음 묶음의 상한
- `draft`: `SummaryDraft?` 반영한 묶음까지의 요약 / `coveredCount`: 초안에 반영한 기사 수
- `developed`: 반영한 묶음 가운데 `DEVELOPMENT`가 있는지. 하나라도 있으면 라운드의 전개 종류(`kind`)가 `DEVELOPMENT`다
- `earliestCollectedAt`: 초안에 반영한 기사의 가장 이른 수집 시각
- `tokenUsage`: 초안에 반영한 호출들이 쓴 token의 합
- `failingSeq` / `singleFailures`: 기사 한 건만 넣은 호출이 입력 탓으로 실패한 기사의 일련번호와 그 기사의 연속 실패 횟수 (실패가 없으면 null과 0)
- `excludedCount`: 이 라운드가 제외한 기사 수
- `static open(afterSeq, cutSeq, stepSize, now)`: 라운드를 연다
- 파생: `kind`, `finished`(`cursorSeq`가 `cutSeq`와 같은지)
- `apply(step)`: 초안을 묶음의 결과로 바꾸고 읽은 자리를 옮긴다. 묶음이 지금 `cursorSeq`에서 시작하지 않거나, `cutSeq`를 넘거나, 기사가 `stepSize`보다 많으면 거부한다. 줄어 있던 상한은 처음 값으로 돌아간다
- `reactionToInputFailure(throughSeq, articleCount, policy)`: 입력 탓 실패에 할 일을 `InputFailureReaction`으로 답한다
- `shrink(articleCount)`: 다음 묶음의 상한을 실패한 묶음 기사 수의 절반으로 줄인다
- `countSingleFailure(seq)`: 기사 한 건만 넣은 호출의 실패를 센다. 앞서 실패한 기사와 다른 기사면 1부터 다시 센다
- `skipExcluded(seq)`: 제외한 기사를 지나간다. 다음 묶음의 상한은 1이다
- `skipAwaiting(throughSeq)`: 분리 응답을 기다리게 된 묶음을 지나간다. 줄어 있던 상한은 처음 값으로 돌아간다
- `finish()`: 초안을 그대로 두고 읽은 자리를 끝으로 옮긴다

범위는 여는 시점에 정해진다. 그 뒤에 붙은 기사는 다음 라운드가 싣는다.

### 묶음의 결과(SummaryStep) · 초안(SummaryDraft)

_Value Object_

- `SummaryStep`: LLM 호출 한 번이 낸 결과. 묶음을 읽을 때의 `cursorSeq`(`afterSeq`)와 묶음의 마지막 일련번호, 기사 수, 가장 이른 수집 시각, 전개 종류, 초안, 사용 token 수를 갖는다. `NEW_STORY`는 초안에 반영하지 않으므로 만들 수 없다
- `SummaryDraft`: 버전으로 확정하기 전의 제목, 본문, 감성과 그것을 만든 모델

### 라운드 정책(SummaryRoundPolicy)

_Value Object_

- `maxArticlesPerStep`: LLM 호출 한 번에 넣는 기사 수의 상한 (1 이상)
- `singleFailureThreshold`: 기사 한 건이 연속으로 몇 번 실패하면 제외하는지 (1 이상)
- `maxExclusionsPerRound`: 한 라운드가 제외할 수 있는 기사 수
- `maxConsecutiveRestarts`: 기사 수가 어긋난 라운드가 연속으로 몇 번 나오면 격리하는지 (1 이상)

### 요약을 맡은 표시(SummaryClaim) · 재시도 간격(SummaryRetryPolicy)

_Value Object_

- `SummaryClaim`: `token`(맡을 때마다 새로 만드는 UUID)과 `expiresAt`. `expired(now)`는 다른 워커가 이어 맡을 수 있는지 답한다
- `SummaryRetryPolicy`: `baseDelay`에서 시작해 연속으로 미룰 때마다 두 배씩 늘고 `maxDelay`에서 멈춘다. `delayAfter(attempts)`

### 입력 탓 실패에 할 일(InputFailureReaction)

_Enum_

| 값 | 조건 | 할 일 |
| --- | --- | --- |
| `SHRINK` | 묶음이 두 건 이상 | 묶음을 줄여 다시 부른다 |
| `RETRY` | 한 건이고 연속 실패가 `singleFailureThreshold` 미만 | 같은 기사로 다시 부른다 |
| `EXCLUDE` | 연속 실패가 기준에 닿고 제외한 수가 `maxExclusionsPerRound` 미만 | 그 기사를 제외한다 |
| `QUARANTINE` | 연속 실패가 기준에 닿고 제외한 수가 상한에 닿음 | story를 격리한다 |

입력 탓 실패는 시도한 모델 후보 전부가 입력 탓으로 끝난 실패(`LlmProviderException.allInput`)와, 응답으로 초안을 만들지 못한 실패다.

### story 기사 사본(AiStoryArticle)

_Entity_

story에 붙은 기사의 사본이다.
같은 제목인지는 기사를 기록할 때 판정하고, story가 병합돼도 다시 판정하지 않는다.

#### 속성(Attributes)

- `newsId`: 기사 식별 UUID
- `storyId`: `StoryId` 소속 story
- `source` / `title` / `excerpt` / `url`: 출처, 제목, 발췌문, URL (제목과 발췌문은 trim 저장)
- `publishedAt`: 발행 시각 / `collectedAt`: 수집 시각 / `attachedAt`: story에 붙은 시각
- `seq`: story 안의 일련번호
- `status`: `AiStoryArticleStatus`
- `exclusion`: `ArticleExclusion?` 요약에서 제외한 기록 (제외하지 않았으면 null)
- `split`: `ArticleSplit` 분리 요청과 분리의 기록
- 파생: `titleKey`(`StoryTitleKey`), `awaitingSplit`(분리 응답을 기다리는지)

#### 행위(Behaviors)

- `static create(...)`: `ACTIVE`로 만든다 / `static restore(...)`: 저장소 snapshot을 복원한다
- `markRepeated()`: 같은 제목이 이미 있는 기사(`REPEATED`)로 표시한다
- `exclude(exclusion)`: 요약에서 제외한 기사(`EXCLUDED`)로 표시한다
- `restoreTo(storyId, seq)`: 제외한 기사를 새 일련번호의 `ACTIVE`로 되돌리고 제외 기록을 지운다
- `acknowledgeExclusion(now)`: 제외를 되돌리지 않기로 확인한 시각을 남긴다
- `awaitSplit(requestId, now)`: 분리 요청의 응답을 기다리는 기사(`SPLIT_PENDING`)로 표시한다
- `moveBySplit(storyId, seq, splitAt)`: 분리로 옮긴다. 기다리던 기사는 `ACTIVE`로 돌아간다
- `returnFromSplit(seq, reason)`: 분리가 거절된 기사를 새 일련번호의 `ACTIVE`로 되돌린다
- `moveByMerge(storyId, seq)`: 병합으로 옮긴다. 상태는 그대로다

#### 규칙(Rules)

- `source`·`title`·`excerpt`·`url`은 빈 값일 수 없다.
- 일련번호는 1 이상이다.
- 같은 제목의 기사는 `ACTIVE`인 기사와만 비교한다.
- 제외 기록은 `EXCLUDED`인 기사에만 있다.
- `ACTIVE`인 기사만 제외할 수 있고, 관리자만 되돌릴 수 있다. 앞 일련번호는 워터마크가 지나갔을 수 있어 새 번호를 준다.
- 흡수된 story에 남은 제외 기사는 흡수 체인 끝의 story로 되돌린다.
- 워터마크 이하에서 제외된 기사는 그 사건이 분리로 떠났어도 놓인 story로 되돌린다.
- 원 기사가 제외돼도 그 제목 때문에 `REPEATED`가 된 기사는 요약 대상이 되지 않는다.
- 병합과 분리는 워터마크 위의 `ACTIVE`·`EXCLUDED` 기사와 모든 `SPLIT_PENDING` 기사를 옮긴다. 워터마크 이하의 기사와 `REPEATED` 기사는 놓인 story에 남긴다.
- 원 기사가 분리로 떠나고 같은 제목의 `REPEATED` 기사만 남으면 그 기사는 놓인 story에서 요약되지 않는다.
- 분리의 도착 story가 기사가 놓인 story이면 `SPLIT_PENDING` 기사만 새 일련번호로 되돌린다.
- 거절은 기사의 `requestId`가 응답의 `requestId`와 같을 때만 반영한다.

### 기사 상태(AiStoryArticleStatus)

_Enum_

- `ACTIVE`: 요약에 싣는 기사다. 워터마크 위면 미요약이고 아래면 요약됐다
- `REPEATED`: 같은 story에 같은 제목이 이미 있어 저장만 하는 기사다. 일련번호는 받는다
- `EXCLUDED`: 입력 탓 실패가 이어지거나 관리자가 빼서 요약에서 제외한 기사다
- `SPLIT_PENDING`: 분리 요청의 응답을 기다리느라 요약에 싣지 않는 기사다. 미요약 수에서 빠지고 워터마크가 지나간다

### 기사 분리 기록(ArticleSplit) · 거절 사유(SplitRejectionReason)

- `ArticleSplit`: _Value Object_
  - `requestId` / `requestedAt`: 응답을 기다리는 요청과 그 시각 (기다리지 않으면 null)
  - `rejected`: 거절되어 다시 분리를 요청하지 않을 기사인지
  - `mismatches`: story의 소속이 어긋나 거절된 횟수
  - `splitAt`: 이 기사를 옮긴 마지막 분리의 시각 (옮긴 적이 없으면 null)
  - `request(requestId, now)` / `reject(reason)`: 요청을 보낸 기록과 거절된 기록을 만든다
  - `supersedes(splitAt)`: 그 시각이나 그 뒤의 분리가 이미 이 기사를 옮겼는지 답한다
- `SplitRejectionReason`: _Enum_
  - 다시 요청해도 답이 같은 사유: `TOO_SIMILAR`, `ALL_ARTICLES`, `AUTO_SPLIT_DISABLED`, `STORY_CLOSED`. 한 번에 `rejected`가 된다
  - 소속이 어긋난 사유: `STORY_MERGED`, `NOT_IN_STORY`. 두 번째 거절에서 `rejected`가 된다
- 분리로 옮긴 기사의 기록은 `splitAt`만 남는다. 앞 story에서 받은 거절은 옮긴 story에 이어지지 않는다.

### 기사 제외 기록(ArticleExclusion) · 사유(ArticleExclusionReason)

- `ArticleExclusion`: _Value Object_
  - `reason` / `excludedAt`: 제외한 사유와 시각
  - `attempts`: 마지막 호출의 모델 후보별 시도 (관리자가 뺐거나 초안을 만들지 못했으면 빈 목록)
  - `acknowledgedAt`: 관리자가 되돌리지 않기로 확인한 시각 (확인하지 않았으면 null)
  - `static manual(now)`: 관리자가 뺀 기록을 확인된 상태로 만든다
  - `acknowledge(now)`: 확인한 시각을 남긴다. 이미 확인했으면 처음 시각을 그대로 둔다
- `ArticleExclusionReason`: _Enum_. `INPUT_FAILURE`(모델 후보 전부가 입력 탓으로 실패), `INVALID_DRAFT`(응답으로 초안을 만들지 못함), `MANUAL`(관리자가 뺌)

### story 스냅샷(StorySnapshot)

_Value Object_

- `sourceVersion`(0 이상) / `keywords`(하나 이상) / `articleCount`(1 이상): 이벤트가 실어 온 한 시점의 story 상태

### 미요약 기사(PendingArticles)

_Value Object_

- `count` / `oldestAttachedAt`: 미요약 기사 수와 가장 이른 붙은 시각. 수가 0일 때만 시각이 null이다

### 요약 예정 시각 정책(SummarySchedulePolicy)

_Value Object_

- `minNewArticles` / `minInterval` / `maxWait` / `firstMaxWait`: 바로 요약하는 미요약 수, 버전 사이의 최소 간격, 마지막 버전 뒤의 대기 상한, 첫 버전의 대기 상한
- `dueAt(pendingCount, oldestPendingAt, latestVersionAt, now)`: 라운드가 없는 story를 요약할 시각을 답한다

| 상태 | 요약할 시각 |
| --- | --- |
| 격리됨 | null |
| 라운드가 열려 있음 | 라운드를 연 시각 |
| 미요약 0건 | null |
| 버전이 없고 미요약이 `minNewArticles` 이상 | 계산 시각 |
| 버전이 없고 미요약이 `minNewArticles` 미만 | `oldestPendingAt` + `firstMaxWait` |
| 버전이 있고 미요약이 `minNewArticles` 이상 | `latestVersionAt` + `minInterval` |
| 버전이 있고 미요약이 `minNewArticles` 미만 | `latestVersionAt` + `maxWait` |

- `minInterval`은 0보다 크고 `maxWait` 이하다. `firstMaxWait`는 0보다 크다.

### 제목 비교 값(StoryTitleKey)

_Value Object_

- `value`: 공백, 따옴표, 대소문자를 없앤 제목. 숫자의 부호와 소수점은 남긴다, `of(title)`

### story 식별자(StoryId)

_Value Object_

- `value`: story-service가 발급한 UUID, `of()`

## story 요약 애그리거트

### story 요약(StorySummary)

_Aggregate Root_

story 하나의 요약 버전 하나다. 라운드의 마지막 초안을 확정해 만든다.

#### 속성(Attributes)

- `id`: `StorySummaryId` 요약 식별자
- `storyId`: `StoryId` / `version`: story마다 1부터 1씩 커지는 버전
- `keywords`: `List<AiKeyword>` 요약 시점의 story 키워드
- `fromSeq` / `throughSeq`: 이 버전이 실은 기사의 일련번호 범위 / `newArticleCount`: 그 범위에서 실린 기사 수
- `sourceNewsCount`: 이 버전까지 반영된 기사 수 누적
- `title` / `content`: 요약 제목·본문 (trim 저장)
- `sentiment`: `NewsSummarySentiment` 감성
- `developmentKind`: `StoryDevelopmentKind` 전개 종류
- `provider`: `LlmProvider` 응답한 제공자
- `requestedModel`: 요청에 실은 모델 wire id / `model`: 응답이 보고한 모델 (보고가 없으면 요청 모델)
- `promptVersion`: `PromptVersion`
- `tokenUsage`: `TokenUsage` 이 버전을 만든 호출들의 token 합
- `createdAt`: 생성 시각

#### 행위(Behaviors)

- `static ofRound(story, latest, latestDevelopment, createdAt)`: 열린 라운드의 초안을 다음 버전으로 확정한다
- `static create(...)`: 요약 버전을 생성한다. 키워드 중복을 제거하고 제목·본문을 trim한다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `developmentKindOfNext(judged, content, keywords)`: 이 버전(가장 최근 `DEVELOPMENT` 버전)이 라운드의 전개 종류와 새 버전의 본문·키워드를 받아 새 버전의 전개 종류를 답한다. `DEVELOPMENT`가 아닌 버전에서 부르면 `IllegalStateException`이다

#### 규칙(Rules)

- `(storyId, version)`이 멱등 키다. 저장소 unique index가 버전 하나당 문서 하나를 보장한다.
- 버전은 1 이상이고 첫 버전은 `DEVELOPMENT`여야 한다. `NEW_STORY`인 버전은 없다.
- 키워드는 하나 이상이어야 하고 새 기사 수는 1 이상 일련번호 범위의 크기 이하여야 하며, 누적 기사 수는 새 기사 수 이상이어야 한다.
- 제목·본문·모델·요청 모델은 빈 값일 수 없다.
- 전개 종류가 `DEVELOPMENT`인 라운드의 본문(trim)이 가장 최근 `DEVELOPMENT` 버전의 본문과 글자까지 같고 새 버전의 키워드가 모두 그 버전에 있으면 새 버전은 `NO_CHANGE`다. 제목은 보지 않고, 라운드의 `NO_CHANGE`는 그대로 둔다.
- 키워드는 `AiKeyword` 값이 같으면 같은 키워드다.

### story 요약 식별자(StorySummaryId)

_Value Object_

- `value`: 요약 식별 UUID, `newId()` / `of()`

### 전개 종류(StoryDevelopmentKind)

_Enum_

- `NEW_STORY`: 묶음의 기사 전부가 이 story와 다른 사건이다. 묶음의 판정에만 있고 버전에는 없다
- `DEVELOPMENT`: 직전 요약에 없던 정보가 더해졌다. 요약 생성 이벤트를 낸다
- `NO_CHANGE`: 직전 요약 대비 새 정보가 없다. 이벤트를 내지 않는다
- LLM은 묶음마다 이 값으로 답하고, 이벤트는 버전에 저장된 값을 따른다. 둘이 다른 경우는 story 요약 규칙에 있다.

### 감성(NewsSummarySentiment)

_Enum_

- `POSITIVE`, `NEUTRAL`, `NEGATIVE`, `UNKNOWN`

## 실행 기록

### AI 실행(AiRun)

_Aggregate Root_

키워드 확장 한 번의 실행 이력이다. 몇 키워드를 성공·실패했고 어느 모델이 응답했는지의 판단 근거를 로그가 아니라 DB에 둔다.

#### 속성(Attributes)

- `id`: `AiRunId` 실행 식별자
- `targetType`: `AiRunTargetType` 실행 대상 유형
- `status`: `AiRunStatus` 실행 상태
- `startedAt` / `finishedAt`: 시작·종료 시각
- `requestedKeywords`: 요청 키워드 수
- `succeededCount` / `failureCount`: 성공/실패 처리 건수
- `failureReason`: `AiFailureReason?` 실패 사유 요약
- `provider` / `model` / `promptVersion`: 실행에 사용한 LLM 정보 (실행 전 실패 시 null)

#### 행위(Behaviors)

- `static start(targetType, requestedKeywords, startedAt)`: `RUNNING`으로 실행을 시작한다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `complete(succeededCount, failureCount, failureReason, provider, model, promptVersion, finishedAt)`: 실행을 완료한다

#### 규칙(Rules)

- `RUNNING` 상태의 실행만 완료할 수 있고, 완료 시각은 시작 시각보다 이전일 수 없다.
- 처리 결과는 성공/실패 둘로 나누며 `requestedKeywords = succeededCount + failureCount`다.
- 완료 상태 결정:
  - 실패와 성공이 섞이면 `PARTIALLY_FAILED`
  - 실패만 있으면 `FAILED`
  - 성공만 있으면 `SUCCEEDED`
  - 전부 0이면 `FAILED` (요청 키워드 0건)
- `SUCCEEDED`가 아니면 실패 사유를 남긴다 (없으면 `UNKNOWN`).
- `AiRun`은 notification/history 장기 이력이 아니라 AI 처리 운영 기록이다.

### 실행 식별자(AiRunId)

_Value Object_

- `value`: 실행 식별 UUID, `newId()` / `of()`

### 실행 상태(AiRunStatus)

_Enum_

- `RUNNING`, `SUCCEEDED`, `PARTIALLY_FAILED`, `FAILED`

### 실행 대상 유형(AiRunTargetType)

_Enum_

- `KEYWORD_EXPANSION`

### 실패 사유(AiFailureReason)

_Enum_

AI 처리 실패 사유 분류다. 실행 기록에 남고, 요약 결과 지표의 이유로도 쓰인다.

- `TIMEOUT`, `RATE_LIMITED`, `CLIENT_ERROR`, `SERVER_ERROR`, `NETWORK_ERROR`,
  `INVALID_RESPONSE`, `UNKNOWN`
- `PROVIDER_UNAVAILABLE`: 호출할 수 있는 LLM 모델이 없어 요청을 보내지 못했다.
- `MODEL_NOT_FOUND`: 제공이 끝났거나 이름이 틀린 모델을 불렀다.
- `ACCOUNT_ERROR`: 제공자 계정 문제. 인증 실패, 결제 필요, 권한이나 한도.

#### 행위(Behaviors)

- `static of(code)`: LLM 실패 코드를 실패 사유로 옮긴다

## outbox 애그리거트

### AI outbox(AiOutbox)

_Aggregate Root_

발행해야 할 도메인 이벤트 1건과 그 발행 상태다. 도메인 상태 변경과 한 트랜잭션으로 기록한다.

#### 속성(Attributes)

- `id`: `AiOutboxId` outbox 식별자
- `eventType`: `AiOutboxEventType` 발행할 topic을 고른다
- `eventKey`: 이벤트 하나를 가리키는 키. 저장소 unique index가 이벤트 하나당 행 하나를 보장한다
- `partitionKey`: Kafka record key. storyId다
- `payload`: 기록 시점에 고정한 계약 JSON
- `status`: `AiOutboxStatus`
- `retryCount`: 재시도 가능한 실패로 끝난 발행 시도 수
- `nextRetryAt`: 다음에 집어갈 수 있는 시각. 생성 시에는 now다
- `lastError`: 마지막 실패 사유
- `publishedAt`: 발행 완료 시각
- `claim`: `AiOutboxClaim?` 발행 소유권
- `createdAt` / `updatedAt`: 생성·갱신 시각

#### 행위(Behaviors)

- `static create(eventType, eventKey, partitionKey, payload, now)`: `PENDING`으로 기록한다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `markPublishing(now, claimedBy)`: 발행을 시작하며 소유권을 잡는다
- `markPublished(now)`: 발행 완료로 옮긴다
- `recordFailure(reason, retryPolicy, now)`: 재시도 가능한 실패를 기록하고 backoff 뒤 다시 발행하도록 `PENDING`으로 돌린다
- `markDead(reason, now)`: 재시도해도 결과가 달라지지 않는 실패를 `DEAD`로 보낸다
- `recoverToPending(now)`: 운영자가 `DEAD`를 다시 발행 대상으로 되돌린다. `retryCount`는 0이 된다

#### 규칙(Rules)

- 전이: PENDING -> PUBLISHING(claim) -> PUBLISHED | DEAD, PUBLISHING -> PENDING(재시도), DEAD -> PENDING(운영자 복구). 자동 복구는 두지 않는다.
- 재시도 횟수에 상한이 없다. 다시 보내도 실패가 그대로인 행만 DEAD가 된다.
- 발행할 행은 이벤트 종류마다 따로 읽는다. 다시 시도할 실패가 나온 종류의 남은 행은 다음 tick으로 넘어가고, 다른 종류는 그대로 발행된다.
- 불변이며 전이 메서드는 새 인스턴스를 반환한다.
- 상태에 맞지 않는 전이 요청은 예외를 던진다.
- 늦은 결과는 도메인이 아니라 저장소의 CAS가 거른다. finalize는 `claim`을 기대값으로 쓴다.
- `claim`은 PUBLISHING에서만 존재하고, PUBLISHED는 `publishedAt`을 갖는다.
- `eventKey`·`partitionKey`·`payload`는 빈 값일 수 없다.

### 발행 소유권(AiOutboxClaim)

_Value Object_

- `claimedBy`, `claimedAt`. PUBLISHING 상태에서만 존재한다
- `claimedBy`는 빈 값일 수 없다

### outbox 식별자(AiOutboxId) · 상태(AiOutboxStatus) · 이벤트 종류(AiOutboxEventType)

- `AiOutboxId`: _Value Object_. outbox 식별 UUID
- `AiOutboxStatus`: _Enum_. `PENDING`, `PUBLISHING`, `PUBLISHED`, `DEAD`. PUBLISHED와 DEAD가 종료 상태다
- `AiOutboxEventType`: _Enum_. `SUMMARY_CREATED`(story 요약 버전), `STORY_SPLIT_REQUESTED`, `STORY_QUARANTINED`, `STORY_ARTICLES_EXCLUDED`

### 재시도 정책(AiOutboxRetryPolicy)

_Value Object_

- `baseDelay`, `maxDelay`, `multiplier`, `jitterRatio`
- `backoff(attempts)`: 지수 backoff를 `maxDelay`에서 자른 뒤 ±jitter를 더한 대기 시간이다

## LLM 호출 단위

`domain/llm`의 enum이 어느 규격의 어느 제공자·모델을 어느 용도로 부르는지 정한다. 주소·키·시간·후보 순서만 yaml이다.

후보가 실패하면 실패의 종류와 관계없이 다음 후보를 부르고, 한 요청에서 후보 하나는 한 번만 부른다. 서킷, cooldown, hold의 상태는 인스턴스마다 따로 갖는다.

### API 규격(LlmApi)

_Enum_

- `OPENAI_CHAT_COMPLETIONS`
- 요청·응답 JSON의 모양. 코드가 분기하는 유일한 축이며 규격마다 전송 client 하나가 있다.

### 제공자(LlmProvider)

_Enum_

- `GROQ`, `MISTRAL`, `OLLAMA`, `OPENROUTER`, `TOGETHER`, `CEREBRAS`, `MOONSHOT`
- 속성: `code`(영속 문서·이벤트·서킷 이름에 쓰는 고정 문자열), `api`
- 한 계정으로 부르는 서비스 하나.
- 상수명은 회사명이고 과금 상태는 이름에 넣지 않는다.

### 모델(LlmModel)

_Enum_

- `GROQ_QWEN3_27B`, `MISTRAL_SMALL_2603`, `OLLAMA_QWEN3_9B`
- 속성: `provider`, `code`(요청에 싣는 wire id), `options`(`LlmRequestOptions`), `qualifiedCode`(`provider.code/code`, 파생)
- 실호출 검증을 통과한 것만 둔다.
- 제공이 끝난 모델은 상수를 지운다.
- `-latest` 같은 이동 alias는 쓰지 않는다.

### 용도(LlmUse)

_Enum_

- `STORY_SUMMARY`, `KEYWORD_EXPANSION`
- `LlmProviderPort`의 메서드와 1:1이다.
- 용도마다 후보 모델의 순서가 따로 있다.
- 순서에 이름을 붙인 모델 조합 가운데 하나를 고르고, 로컬 모델이 언제나 마지막 후보다 (계획, 미구현).

### 과금 방식(LlmBilling)

_Enum_

- `FREE_TIER`, `METERED`, `SUBSCRIPTION`, `SELF_HOSTED`
- 제공자 계정의 속성이라 yaml이 정한다. `SELF_HOSTED`만 인증 키가 없어도 된다.
- `METERED`는 실호출 검증에서 별도 클래스로 opt-in한다.

### 요청 옵션(LlmRequestOptions / ReasoningEffort / Thinking)

_Value Object_

- `reasoningEffort`: `OMIT`, `NONE`, `LOW`, `MEDIUM`, `HIGH`, `MAX`
- `thinking`: `OMIT`, `ENABLED`, `DISABLED`
- `OMIT`은 요청에 그 필드를 싣지 않는다.
- 모든 모델 상수가 모든 값을 명시한다. 새 값이 생기면 컴파일이 누락을 잡는다.
- 생각의 몫: 요청의 출력 상한을 정할 때 프롬프트의 `maxTokens`에 더하는 token 수. 생각하지 않는 모델은 0이다 (계획, 미구현).

### 프롬프트(LlmPrompt / StorySummaryPrompt / KeywordExpansionPrompt)

_Value Object_

- `use`, `version`(`PromptVersion`), `system`, `maxTokens`
- 용도마다 object 하나가 본문과 버전을 한 파일에 둔다.
- 본문·입력 모양·출력 형식이 바뀔 때만 버전을 올리고 모델 교체는 대상이 아니다.
- user 메시지는 자연어가 아니라 입력 객체의 JSON이다.
- system이 입력 값을 인용 데이터로 선언해 기사 제목·키워드 속 지시문이 명령으로 읽히지 않게 한다.
- story 요약 입력은 story 키워드, 직전 버전 요약(`StorySummaryPrompt.PreviousSummary`, 첫 버전은 null), 새 기사(`StorySummaryPrompt.Article`: source·title·excerpt·publishedAt)다.
- story 요약 응답에는 `developmentKind`가 더해진다.
- story 요약 입력은 키워드 20개까지 싣고 키워드와 기사의 제목·발췌문·출처를 문자 수 상한에서 자른다. 기사가 20건을 넘는 요청은 받지 않는다.
- `developmentKind`가 `NEW_STORY`여도 제목과 본문은 직전 요약에 새 기사를 더한 요약으로 받는다.

### 입력 token 예산(LlmInputBudget)

_Value Object_

- `maxInputTokens`: 한 번에 보낼 수 있는 입력 token 수. system prompt, 직전 요약, 기사를 합한 크기이며 1 이상
- `tokensPerCharMin`, `tokensPerCharMax`: 글자 하나가 차지하는 token 수의 하한과 상한. 하한은 0보다 크고 상한 이하
- 보낼 token 수는 상한으로 어림한다. `LlmProviderPort.fittingArticleCount`는 어림한 수가 예산 이하인 가장 큰 기사 수를 돌려주고, 후보가 여럿이면 가장 작은 수를 쓴다. 기사가 있으면 1 이상이다.
- 응답이 보고한 입력 token 수가 하한으로 어림한 수보다 적으면 서버가 입력을 자른 것으로 본다. token 수를 보고하지 않은 응답은 판정하지 않는다.

### 프롬프트 버전(PromptVersion)

_Value Object_

- `of()`에서 trim, 빈 값 불가.
- 키워드 확장 저장 키의 일부다. 올리면 같은 키워드도 새 프롬프트로 다시 확장하고, 올리지 않으면 옛 결과를 재사용한다.
- story 요약 버전에는 기록 필드로 남는다.

## LLM 실패 모델

### LLM 실패(LlmFailure)

_Value Object_

LLM 호출 실패 하나를 표준 코드와 함께 보존하는 값이다.
소비처가 내리는 판단마다 파생 프로퍼티가 하나 있고, 판단 축은 모두 `code`에서 파생한다.

#### 속성(Attributes)

- `code`: `LlmFailureCode` 표준 실패 코드
- `model`: `LlmModel?` 실패를 낸 모델. 후보를 하나도 부르지 못한 실패는 null
- `provider`: `LlmProvider?` `model`의 제공자 (파생)
- `message`: 실패 메시지 (기본값 `code.defaultMessage`, 빈 값 불가)
- `statusCode`: 외부 HTTP status code
- `retryAfterMillis`: 429의 Retry-After (음수 불가)
- `responseExcerpt`: 실패한 응답의 앞 500자. 응답을 받지 못했으면 null. 기사의 글이 섞일 수 있어 로그, 지표, 이벤트에 싣지 않는다
- `attribution`: `LlmFailureAttribution` — `code`에서 파생
- `transient`: 다음 tick이나 다음 후보에서 저절로 풀리는가 — `code`에서 파생

#### 행위(Behaviors)

- `fromActualCall`: 실제로 제공자를 호출해서 얻은 실패인가. `attribution != NONE`
- `recordsInCircuit`: 서킷 브레이커에 실패로 기록할 것인가. 실제 호출이고 transient
- `holdsModel`: 이 모델을 한동안 후보에서 뺄 것인가. `MODEL`이고 transient가 아님
- `holdsProvider`: 이 제공자의 모든 모델을 한동안 뺄 것인가. `PROVIDER`이고 transient가 아님

#### 규칙(Rules)

- 두 축은 `code`에서 파생한다. 코드와 어긋난 축을 가진 실패를 만들 수 없다.
- 응답 계약 위반은 모델이 살아 있다는 증거이고, 404·402는 한 건으로 확정이라 서킷의 표본이 아니다.
- 입력의 양이 넘친 실패는 입력을 줄이면 풀리므로 모델을 보류하지 않는다. 기사 한 건이나 키워드 확장처럼 더 줄일 수 없는 입력도 넘치면 가드가 그 모델을 보류한다.
- 기사 제외와 story 격리의 판단은 여기 없다. 실패 하나가 아니라 시도한 후보 전부의 책임으로 정하므로 `LlmProviderException.allInput`이 맡는다. 시도한 후보 가운데 하나라도 입력의 양이 넘쳤는지는 `LlmProviderException.inputTooLarge`가 알려 준다.
- provider 원문 실패 코드는 우리 분류 체계와 섞지 않는다. 보존이 필요해지면 별도 필드로 추가한다.

### 모델 후보의 시도(LlmAttempt)

_Value Object_

모델 후보 하나를 불러 실패한 기록이다. 기사 제외 기록과 격리 기록이 갖는다.

- `model`: `provider.code/code` 꼴의 모델 이름 / `failureCode`: `LlmFailureCode` / `httpStatus`: 응답의 상태 (없으면 null)
- `responseExcerpt`: 실패한 응답의 앞부분. 기사의 글이 섞일 수 있어 이벤트와 로그에 싣지 않는다
- `static of(failure)`: 모델을 실제로 부른 실패를 옮긴다

### LLM 실패 코드(LlmFailureCode)

_Enum_

ai-service가 정의한 표준 LLM 실패 코드다. 각 상수가 `code`, `defaultMessage`, `attribution`, `transient`를 갖는 실패 분류의 유일한 기준이다.

| 코드 | 상황 | attribution | transient |
| --- | --- | --- | --- |
| `LLM_MODEL_NOT_FOUND` | 404 | MODEL | false |
| `LLM_REQUEST_REJECTED` | 400·422 | INPUT | false |
| `LLM_INPUT_TOO_LARGE` | 413, 200이지만 서버가 입력을 자른 것으로 보임 | BUDGET | false |
| `LLM_UNAUTHORIZED` | 401 | PROVIDER | false |
| `LLM_PAYMENT_REQUIRED` | 402 | PROVIDER | false |
| `LLM_FORBIDDEN` | 403 | PROVIDER | false |
| `LLM_RATE_LIMITED` | 429 | PROVIDER | true |
| `LLM_SERVER_ERROR` | 5xx | PROVIDER | true |
| `LLM_TIMEOUT` | timeout | PROVIDER | true |
| `LLM_NETWORK_ERROR` | 연결·I/O | PROVIDER | true |
| `LLM_INVALID_RESPONSE` | 200이지만 JSON 계약 위반, 빈 content, 범위를 벗어난 응답 값(음수 token 수) | INPUT | false |
| `LLM_OUTPUT_TRUNCATED` | 200이지만 출력이 `max_tokens`에서 끊김(`finish_reason`이 `length`) | MODEL | true |
| `LLM_NOT_PERMITTED` | 서킷·cooldown·hold가 호출 전에 막음 | NONE | true |
| `LLM_UNKNOWN_ERROR` | 그 외 | PROVIDER | true |

모델이 답하기를 거절한 응답의 코드를 따로 둔다. 책임은 INPUT이고 transient가 아니다 (계획, 미구현).

### LLM 실패 책임(LlmFailureAttribution)

_Enum_

LLM 실패의 책임이 어디 있는가다. 같은 실패라도 책임에 따라 다음 판단이 갈린다.

- `INPUT`: 이 요약·확장 대상(story나 키워드)의 요청이나 응답. 다른 모델도 같은 결과를 줄 수 있다.
- `BUDGET`: 한 번에 보낸 입력의 양. 입력을 줄이면 같은 모델을 다시 부를 수 있다.
- `MODEL`: 모델 하나. 그 모델만 빼면 된다.
- `PROVIDER`: 계정과 endpoint. 그 제공자의 모든 모델이 같다.
- `NONE`: 우리 가드가 호출 전에 막았다. 어느 쪽 상태도 말해 주지 않는다.

### 토큰 사용량(TokenUsage)

_Value Object_

- `inputTokens` / `outputTokens`: 각 0 이상
- `totalTokens`: 합계 (파생)

## 키워드 확장 애그리거트

### 키워드 확장(KeywordExpansion)

_Aggregate Root_

키워드 하나를 LLM으로 확장한 결과다.

#### 속성(Attributes)

- `id`: `KeywordExpansionId` 확장 식별자
- `keyword`: `AiKeyword` 원본 키워드
- `expandedKeywords`: `List<ExpandedKeyword>` 확장 키워드 목록
- `provider`: `LlmProvider` / `requestedModel` / `model` / `promptVersion`: 사용한 LLM 정보
- `createdAt`: 생성 시각

#### 행위(Behaviors)

- `static create(...)`: 확장 결과를 생성한다. 원본과 같은 키워드(대소문자 무시)를 제거하고, 소문자 기준으로 중복을 제거한다
- `static restore(...)`: 저장소 snapshot을 복원한다

#### 규칙(Rules)

- 정규화 후 확장 키워드는 하나 이상이어야 한다.
- 확장 키워드는 원본 키워드와 함께 추적되어야 한다.
- 같은 원본 키워드, prompt version 조합은 중복 저장하지 않는다 (저장소 unique 제약).
- model은 기록 필드다.
- LLM 응답이 비어 있거나 파싱할 수 없으면 실패로 처리하고 결과를 저장하지 않는다.

### 확장 식별자(KeywordExpansionId)

_Value Object_

- `value`: 확장 식별 UUID, `newId()` / `of()`

### AI 키워드 / 확장 키워드(AiKeyword / ExpandedKeyword)

_Value Object_

- 원본 키워드 / 확장 키워드. `of()`에서 trim, 빈 값 불가.

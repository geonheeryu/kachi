# 034. ai-service story 요약

> 미구현. 이슈 #62. 지금 동작은 ai-service/README.md

## 배경

ADR 031은 요약 단위를 키워드에서 story로 바꿨고, ADR 033은 story-service가 기사를 story로 조립해 `story.article.attached`·`story.merged`·`story.split`을 발행하게 했다.
분리 요청의 응답은 `story.split`과 `story.split-rejected`로 온다.
이 ADR은 그 이벤트를 받아 story 단위로 요약하는 ai-service 쪽 결정을 담는다.

지키는 기준은 하나다. story에 붙은 기사는 중복 없이, 누락 없이 알림까지 간다.
알림을 내지 않는 경우는 규칙으로 정해져 있고 지표로 드러난다.

정해야 하는 것은 다음이다.

1. 요약에 필요한 story와 기사를 어디서 읽는가.
2. 언제, 누가 요약을 실행하는가.
3. LLM 한 번에 넣을 수 있는 기사 수와 요약 버전, 알림의 관계.
4. 같은 기사가 두 번 요약되거나 빠지지 않게 무엇으로 막는가.
5. LLM이 실패할 때 무엇을 재시도하고 무엇을 멈추는가.
6. 요약 결과와 멈춘 건을 누구에게 어떤 이벤트로 알리는가.

LLM 호출 하나가 요약 버전 하나이고 버전 하나가 알림 한 통이면, 모델에 한 번에 넣을 수 있는 기사 수가 알림의 수와 지연을 정한다.
2026-11-12 로컬 실기동에서 story 하나가 13분 동안 버전 23개를 만들었고 버전 간격의 중앙값은 33초였다.
버전에 간격을 두면 알림은 줄지만, 호출당 기사 수가 버전당 기사 수이므로 미요약 N건이 N을 호출당 기사 수로 나눈 횟수만큼의 간격을 기다린다.

## 검토한 선택지

| 질문 | 선택지 | 채택 |
| --- | --- | --- |
| story·기사 읽기 | story-service internal API 조회 / 이벤트로 받은 사본 | 이벤트 사본 |
| 호출과 버전의 관계 | 호출 하나가 버전 하나 / 버전 하나가 호출 여럿 | 버전 하나가 호출 여럿 |
| 요약 실행 | 소비 스레드의 즉시 요약과 주기 tick / 예정 시각을 집는 워커 하나 | 워커 하나 |
| 미요약 판별 | `attachedAt` 시각 비교 / 기사마다 실린 버전 표시 / story별 일련번호와 워터마크 | 일련번호와 워터마크 |
| 버전 간격 | 간격 없음 / 발송 쪽 쿨다운 / 버전 생성 쪽 최소 간격 | 버전 생성 쪽 최소 간격 |
| 호출당 묶음 | 기사 건수 / 입력 token 예산 / 둘 다 | 둘 다 |
| 입력 탓 실패 | story 전체 격리 / 원인 기사까지 좁혀 그 기사만 제외 | 기사 제외 |
| `NEW_STORY` 판정 | 알림 없음 / 원 story의 알림으로 발행 / story-service에 분리 요청 | 분리 요청 |
| 멱등 | 기사 id 집합 해시 / `(storyId, version)` | `(storyId, version)` |

## 결정

### 단위는 step, 라운드, 버전, 알림이다

| 단위 | 경계 | 멱등 |
| --- | --- | --- |
| step | LLM 호출 한 번. 라운드 안에서 `seq` 순으로 자른 기사 묶음 | claim token과 직전 `cursorSeq`를 확인한 story CAS |
| 라운드 | 라운드를 열 때 고정한 `cutSeq`까지의 미요약 전부 | story 문서의 라운드 상태(story당 하나) |
| 버전 | 라운드 하나의 결과 | `(storyId, version)` unique index |
| 알림 | 발행된 버전 하나 | ADR 035의 requestId |

- LLM 입력 상한은 step의 크기만 정한다. 버전과 알림의 수는 라운드가 정한다.
- 미요약이 몇 건이든 라운드 하나가 버전 하나를 만든다. 미요약 10,000건도 버전 하나, 알림 한 통이다.

### story와 기사는 사본이다

story의 정본은 story-service이고 기사 사실의 정본은 collector다.
ai-service는 이벤트가 실어 온 값으로 `AiStory`·`AiStoryArticle` 사본을 만들고, 요약은 이 사본만 읽는다.
story-service를 조회하지 않으므로 story-service가 내려가 있어도 이미 받은 기사는 요약된다.

- 기사는 story에 기록될 때 story별 단조 번호 `seq`를 받는다. 번호는 기록 트랜잭션에서 story CAS 아래 `lastSeq + 1`로 매긴다.
- `AiStory.summarizedThroughSeq`가 워터마크다. `seq`가 이 값 이하인 기사는 요약됐거나, 제외됐거나, 분리 보류(`SPLIT_PENDING`)다.
- 미요약 기사는 `seq`가 워터마크보다 크고 제외도 분리 보류도 아닌 기사다.
- 기사마다 실린 버전을 표시하지 않는다. 표시 방식은 버전 하나의 확정 트랜잭션이 실린 기사 수만큼 문서를 고치므로 버전당 기사 수에 상한이 필요하다.
- 시각 비교를 쓰지 않는다. 재전달과 순서 역전에서 같은 기사가 빠지거나 두 번 실린다.
- 요약 버전은 실은 범위(`fromSeq`, `throughSeq`)와 기사 수를 갖는다. 기사가 어느 버전에 실렸는지는 이 범위로 찾는다.
- story-service의 이벤트는 그 story의 `Story.version`과 그 시점의 키워드·기사 수 스냅샷을 싣는다. `AiStory.sourceVersion`은 반영한 스냅샷의 version이다.
- 이벤트의 version이 `sourceVersion`보다 높을 때만 키워드와 기사 수를 그 스냅샷으로 교체한다. `sourceVersion`이 없는 story는 첫 스냅샷을 그대로 받는다.
  - attach, 병합, 분리는 topic이 달라 도착 순서가 발행 순서와 다르다. 합집합으로 키우면 분리로 떠난 키워드가 늦게 온 attach로 되살아나고, 도착 순서로 덮으면 새 키워드가 옛 스냅샷에 지워진다.
- 스냅샷은 이벤트의 storyId가 기록 대상 story와 같을 때만 반영한다. 흡수된 story로 온 기사는 흡수한 story에 기록되지만 그 이벤트의 version은 흡수된 story의 번호다.
- `AiStory`의 모든 쓰기는 version CAS다(ADR 024). 기사 기록이 문서 전체를 교체하므로 필드 단위 갱신을 섞으면 라운드 상태가 되돌아간다.

### 요약 예정 시각은 story 문서에 저장한다

`AiStory.summaryDueAt`은 워커가 이 story를 집을 시각이다. 상태가 바뀌는 전이마다 계산해 저장하고, 워커는 이 값의 오름차순으로 집는다.

| 상태 | `summaryDueAt` |
| --- | --- |
| 미요약 0건, 흡수됨, 격리됨 | null |
| 라운드가 열려 있음 | 라운드를 연 시각 |
| 미요약이 `min-new-articles` 이상이고 버전이 없음 | 계산 시각 |
| 미요약이 `min-new-articles` 이상이고 버전이 있음 | 마지막 버전 시각 + `min-interval` |
| 미요약이 `min-new-articles` 미만 | 기준 시각 + `max-wait` |

- 기준 시각은 마지막 버전 시각이고, 버전이 없으면 가장 오래된 미요약 기사의 `attachedAt`이다. 마지막 버전이 `max-wait`보다 오래된 story는 기사 한 건으로도 라운드가 열린다.
- 기사 기록, 병합, 분리는 `summaryDueAt`을 앞당길 수만 있다. 저장된 값과 새로 계산한 값 중 이른 쪽을 쓴다. 기록마다 계산 시각으로 덮으면 기사가 계속 붙는 story의 예정 시각이 계속 밀린다.
- 버전 확정, 격리 해제, 기사 복구는 `summaryDueAt`을 새로 계산한다.
- `retryAfter`가 있으면 `summaryDueAt`은 표의 값과 `retryAfter` 중 늦은 쪽이다. 일시 실패의 backoff와 claim 반납이 `retryAfter`를 쓴다.
- 한 story의 버전은 마지막 버전 시각에서 `min-interval`이 지나야 다음 버전을 만든다. 첫 버전은 간격과 무관하다.
- 간격은 버전 생성에 둔다. 발송 쪽에서 거르면 요약은 그대로 만들어져 LLM 호출이 줄지 않는다.
- 간격은 `developmentKind`와 무관하게 버전 확정 시각부터 센다.
- `min-interval`은 0보다 크고 `max-wait` 이하다. `max-wait`보다 길면 대기 상한이 간격보다 먼저 찬다.
- 조회 조건과 정책이 한 계산에서 나온다. 설정을 바꾸면 그 story의 다음 전이부터 반영된다.

### 소비자는 기록만 한다

`story.article.attached`·`story.merged`·`story.split`·`story.split-rejected`의 소비자는 LLM을 부르지 않는다.
요약을 실행하는 주체가 워커 하나이므로 소비 스레드의 요약과 주기 실행이 같은 story를 두고 경합하지 않는다.

- 기사 기록은 기사 insert와 story CAS(`lastSeq`, 미요약 수, 가장 오래된 미요약 시각, 키워드, `summaryDueAt`)를 한 트랜잭션으로 쓴다.
- 이미 있는 `newsId`는 storyId와 무관하게 중복으로 버린다. 기사의 소속을 바꾸는 것은 병합과 분리 이벤트뿐이다.
- 저장된 storyId가 이벤트의 storyId와 다른 중복은 카운터로 센다.
- 소비자는 다른 이벤트의 도착을 기다리지 않는다. 기다리는 경우는 분리 반영이 대상 기사의 사본을 찾지 못할 때 하나다.
- 다시 처리해도 결과가 정해진 실패는 재시도하지 않고 DLT(`ai.story.dlt`)로 보낸다. 읽을 수 없는 메시지, 계약 위반, 병합의 순환이 해당한다.
  - application이 이 실패를 전용 예외로 던지고 그 타입만 재시도 불가로 등록한다. `IllegalArgumentException`과 `IllegalStateException`을 통째로 보내면 저장소 일시 장애 중의 예외가 기사를 DLT로 보낸다.
  - 분류되지 않은 예외는 그 offset을 상한 없는 backoff로 다시 처리한다.
- DLT에 간 레코드는 원 topic에 다시 발행해 복구한다. 기록이 `newsId`로 멱등이라 다시 받아도 한 번만 기록된다.

### 병합과 분리

`story.article.attached`, `story.merged`, `story.split`, `story.split-rejected`는 topic이 달라 서로 순서가 보장되지 않는다.

- 병합을 받으면 흡수된 story의 워터마크 위 기사를 제외 상태까지 그대로 흡수한 story로 옮기고, 흡수된 story에는 `mergedInto`를 남긴다.
- 옮기는 기사의 새 `seq`는 `흡수한 story의 lastSeq + (옛 seq - 흡수된 story의 워터마크)`다. 순서가 보존되고 새 번호가 모두 흡수한 story의 `lastSeq`보다 크다.
- 흡수된 story의 열린 라운드와 초안은 버린다. 흡수된 story는 버전을 내지 않는다.
- 흡수한 story의 열린 라운드는 유지한다. 옮겨 온 기사는 `cutSeq` 밖이라 초안과 무관하다.
- 병합 이벤트는 흡수한 story의 version과 병합 뒤 스냅샷을 싣는다. 흡수한 story의 사본이 없으면 그 스냅샷으로 story를 연다.
- 흡수된 story의 사본이 없으면 `mergedInto`만 가진 자리표시를 남긴다. `mergedInto`는 항상 사본이 있는 story를 가리킨다.
- 흡수된 story로 온 기사는 `mergedInto`를 끝까지 따라간 story에 기록한다.
- 흡수된 story가 격리 상태였으면 격리 기록을 사유 `MERGED`로 닫는다. 원인 기사는 흡수한 story에서 다시 좁혀진다.
- 흡수된 story에 알리지 않은 제외 기사가 있으면 병합 트랜잭션이 제외 이벤트를 쓴다. 흡수된 story는 라운드를 다시 열지 않아 알릴 다른 시점이 없다.
- 분리를 받으면 대상 기사 가운데 워터마크 위의 것을 새 story로 옮긴다.
  - 새 `seq`는 `도착 story의 lastSeq + (옛 seq - 기사가 놓인 story의 워터마크)`다.
  - 새 story가 흡수됐으면 `mergedInto`를 끝까지 따라간 story로 옮긴다. 흡수된 story는 버전을 내지 않으므로 거기 둔 기사는 요약되지 않는다.
  - 도착 story가 기사가 놓인 story이면 옮기지 않는다.
  - 알리지 않은 제외 기사는 그 표시와 함께 옮긴다.
- 워터마크 이하의 기사는 옮기지 않는다. 원 story의 알림으로 나간 기록이고, 옮기면 다시 알려진다.
  - `SPLIT_PENDING` 기사는 예외다. 어느 알림에도 실리지 않았으므로 `seq`와 무관하게 도착 story의 `lastSeq` 뒤 번호를 받아 미요약으로 옮긴다.
- 병합은 흡수된 story의 `SPLIT_PENDING` 기사를 `seq`와 무관하게 상태 그대로 흡수한 story로 옮긴다. 새 `seq`는 흡수한 story의 `lastSeq` 뒤 번호다. 옛 번호를 두면 흡수한 story의 번호와 겹친다.
- 분리 이벤트는 두 story 각각의 version과 스냅샷을 싣는다. 떠난 기사에만 있던 키워드가 원 story에서 빠져야 그 구독자에게 원 story의 알림이 가지 않는다.
- 분리 대상 기사의 사본이 없으면 예외로 재전달한다. 그 기사의 attach는 분리보다 먼저 발행됐고 attach 소비는 아무것도 기다리지 않는다.
- 병합·분리·수동 제외가 열린 라운드에서 이미 읽은 기사(`seq <= cursorSeq`)를 건드리면 그 트랜잭션에서 초안을 버리고 라운드를 닫는다.
  - `SPLIT_PENDING` 기사만 옮기는 분리는 초안을 버리지 않는다. 초안에 그 기사가 없다.

### 워커가 예정 시각이 지난 story를 집어 라운드를 진행한다

워커는 `summaryDueAt`이 지났고 살아 있는 claim이 없는 story를 `summaryDueAt` 오름차순으로 집는다.

- claim은 `summaryDueAt`과 별도 필드(`token`, `expiresAt`)다. 기사 기록이 `summaryDueAt`을 다시 계산해도 claim의 만료가 밀리지 않는다.
- 워커가 죽으면 claim 만료 뒤 다른 워커가 저장된 초안부터 잇는다.
- 워커는 `poll-delay` 주기로 돌며 빈 자리 수만큼 story를 집고, 집은 story의 처리가 끝나기를 기다리지 않는다. 인스턴스 하나가 함께 처리하는 story는 `concurrency`개까지다.
- 실행 lock, 실행당 story 수 상한, 수동 실행 API는 두지 않는다. 대상이 claim으로 정해지므로 여러 인스턴스가 한 조건으로 집는다.
- 종료할 때는 새 claim을 멈춘다. 종료 유예 안에 끝나지 않은 호출의 claim은 lease 만료로 회수된다.
- claim을 잡는 쓰기도 version을 올린다. 올리지 않으면 claim 전에 읽은 기사 기록이 문서를 교체하면서 claim을 지운다.
- 라운드가 없으면 `cutSeq = lastSeq`, `cursorSeq = 워터마크`로 연다.

step은 다음 순서다.

1. `seq`가 `cursorSeq` 초과 `cutSeq` 이하이고 제외도 분리 보류도 아닌 기사를 `seq` 순으로 읽는다. primary에서 읽는다. 지연된 복제본을 읽으면 워터마크가 읽지 않은 기사를 지나친다.
2. 묶음을 건수 상한과 입력 token 예산 중 먼저 도달하는 쪽에서 자른다.
3. 초안(없으면 최신 버전의 요약)과 묶음으로 LLM을 부른다.
4. 출력을 초안으로, 묶음의 마지막 `seq`를 `cursorSeq`로 저장하고 claim 만료를 연장한다.

- 저장이 CAS에서 어긋나면 LLM을 다시 부르지 않고 story를 다시 읽어 저장만 재시도한다.
- claim token이 다르면 그 step의 결과를 버린다. 다른 워커가 저장된 초안부터 잇고 있다.
- claim 하나는 `max-steps-per-claim`과 `max-claim-duration` 중 먼저 도달하는 쪽에서 끝난다. 끝날 때 claim을 비우고 `retryAfter`를 그 시각으로 둬서 다른 story 뒤로 보낸다.
- claim lease와 `max-claim-duration`은 `STORY_SUMMARY` 후보 timeout의 합보다 길어야 하고, 어기면 기동에 실패한다. 후보가 순서대로 폴백하므로 step 하나의 최악 시간이 그 합이다.

`cursorSeq`가 `cutSeq`에 도달하면 확정한다. 확정은 문서 셋의 트랜잭션이다.

1. story CAS: 워터마크를 `cutSeq`로, 버전 번호와 시각, 미요약 수, 라운드 비움, `summaryDueAt`.
2. 요약 버전 insert.
3. outbox insert(발행하는 종류일 때).

- 트랜잭션의 크기가 기사 수와 무관하므로 버전당 기사 수에 상한이 없다.
- 확정 전에 범위 안에서 제외도 분리 보류도 아닌 기사 수를 세어 라운드가 초안에 반영한 수와 비교한다. 어긋나면 워터마크를 전진시키지 않고 초안을 버려 라운드를 다시 연다.
- 한 story에서 재시작이 연속 3회면 사유 `ROUND_INCONSISTENT`로 격리한다.
- 초안에 반영한 기사가 없는 라운드는 버전 없이 워터마크만 전진시킨다. 범위의 기사가 전부 제외됐거나 분리 보류인 경우다.

### 묶음은 건수 상한과 입력 token 예산으로 자른다

- 건수 상한은 용도의 설정 `max-articles-per-llm-call`이고 값은 20이다.
  - ADR 033의 실기동 측정에서 기사 1,528건이 story 268개로 조립됐다(story당 평균 5.7건). story별 기사 수의 분포는 재지 않았다.
  - 측정으로 정한 값이 아니다. 조정 방법은 후속 절에 있다.
- 입력 token 예산은 모델의 필수 설정 `max-input-tokens`다. 제공자의 기본값을 읽지 않고 선언한다.
  - 예산이 담는 것은 system prompt, 초안, 묶음이다.
  - 예산은 `모델 컨텍스트 - 출력 예약(maxTokens) - 고정 오버헤드` 이하다. 고정 오버헤드는 채팅 템플릿과 특수 token의 몫이다.
- 용도 후보에 든 모델에 예산이 없으면 기동에 실패한다.
- 기동 시 `system prompt + 최대 길이 초안 + 최대 길이 기사 1건`이 예산 이하인지 검증한다.
- 후보가 여럿이면 가장 작은 예산으로 한 번만 자른다. 후보마다 다르게 자르면 응답한 모델에 따라 `cursorSeq`의 전진량이 달라지고, 모든 후보가 한 입력을 거절했다는 판정이 성립하지 않는다.
- 묶음의 token 수는 글자 수에 모델별 계수를 곱해 추정한다. 제공자별 tokenizer를 들이지 않는다.
- 응답의 `inputTokens`를 추정치와 대조한다. 추정 하한보다 작으면 입력이 잘린 것으로 보고 그 step을 실패로 둔다.
- 응답에 usage가 없으면 0이 아니라 모름으로 기록하고 대조를 건너뛴 수를 지표로 낸다.
- 기사 건수만으로 자르지 않는다. 기사 한 건은 제목 200자, 발췌 500자, 출처 50자까지 실리므로 건수는 입력이 모델 한도 안에 든다는 것을 보장하지 못한다.
- `STORY_SUMMARY` 후보는 예산을 실호출로 확인한 모델만 둔다.

### `developmentKind`는 step마다 받는다

LLM은 초안과 묶음을 받아 요약과 `developmentKind`를 돌려준다.

| step의 판정 | 처리 |
| --- | --- |
| `DEVELOPMENT`, `NO_CHANGE` | 출력을 초안으로 저장한다 |
| `NEW_STORY` | 출력을 버리고 묶음의 기사를 분리 보류로 둔다 |

| 초안에 반영한 step | 버전의 종류 | 발행 |
| --- | --- | --- |
| `DEVELOPMENT`가 하나라도 있음 | `DEVELOPMENT` | `ai.summary.created` |
| 전부 `NO_CHANGE` | `NO_CHANGE` | 없음 |
| 없음 | 버전을 만들지 않는다 | 없음 |

- `NEW_STORY`는 묶음의 기사 전부가 초안과 다른 사건이라는 판정이다. story-service가 그 기사들을 잘못 묶었다는 신호다.
- 버전의 종류는 `DEVELOPMENT`와 `NO_CHANGE` 둘이다. `NEW_STORY` 기사는 원 story의 버전에 실리지 않는다.
- 초안도 직전 버전도 없는 step은 응답과 무관하게 `DEVELOPMENT`다. 비교할 요약이 없다.
- 초안은 초안에 반영한 가장 최근 step의 출력이다.
- 최신 버전은 종류와 무관하게 다음 라운드의 직전 요약이다.
- 버전의 종류가 `DEVELOPMENT`로 정해졌어도 앞뒤 공백을 뗀 본문이 가장 최근 `DEVELOPMENT` 버전의 본문과 글자까지 같으면 그 버전은 `NO_CHANGE`다.
  - 요약 생성 이벤트는 `DEVELOPMENT` 버전만 내므로 가장 최근 `DEVELOPMENT` 버전이 마지막으로 발행된 버전이다. LLM이 직전 요약으로 받는 최신 버전과 다를 수 있다.
  - 제목은 비교하지 않는다.
  - `NEW_STORY` 판정에는 적용하지 않는다.
  - 글자가 하나라도 다르면 LLM의 판정을 따른다.
  - 규칙은 domain이 갖고 application은 그 답을 쓴다.
  - 내린 버전도 저장하고 기사를 요약된 것으로 표시한다. 이벤트는 내지 않는다.
  - 근거는 정지 시점의 `story_summaries` 측정이다. 둘째 이후 `DEVELOPMENT` 버전 가운데 가장 최근 `DEVELOPMENT` 버전과 본문이 같은 것이 2026-12-05 가동에서 321건 중 51건, 2026-12-06 가동에서 335건 중 84건이다.
- 한 묶음에 두 사건이 섞이면 `NEW_STORY`가 아니다. 그 기사들은 원 story의 요약에 실린다.
- `developmentKind`가 없거나 모르는 값이면 응답 계약 위반(`LLM_INVALID_RESPONSE`)이다.

### `NEW_STORY` 기사는 분리 요청으로 보류한다

원 story의 알림에 다른 사건을 싣지 않고, story-service가 그 기사들을 새 story로 나누게 한다.
소속의 정본은 story-service이므로 ai-service는 요청만 하고 응답을 반영한다.

- `NEW_STORY` step의 저장은 한 트랜잭션에서 묶음의 기사를 `SPLIT_PENDING`으로 바꾸고, `cursorSeq`를 전진시키고, 분리 요청의 outbox 행을 쓴다.
  - 바꾸는 기사 수는 묶음 상한 이하다.
  - 기사는 보류 중인 요청의 requestId를 갖는다.
- 요청은 `AiStorySplitRequestedEvent`(`ai.story.split-requested`)다. 필드는 requestId, storyId, newsIds, 요청 시각이다.
- requestId는 `split:{storyId}:{묶음의 첫 seq}`다.
- `SPLIT_PENDING` 기사는 미요약이 아니다. 미요약 수에서 빠지고 워터마크가 지나간다.
- story-service는 LLM 판정만으로 나누지 않고 임베딩으로 다시 확인한 뒤, 요청의 모든 기사에 수락(`story.split`) 또는 거절(`story.split-rejected`)로 답한다(ADR 033).
- 수락이면 `story.split` 반영이 그 기사를 새 story의 미요약으로 옮긴다. 새 story의 첫 버전이 그 기사를 알린다.
- 거절이면 기사를 놓여 있는 story에서 새 `seq`의 미요약으로 되돌린다. 놓인 story가 흡수됐으면 `mergedInto`를 끝까지 따라간 story에서 되돌린다.
- 거절 사유가 `TOO_SIMILAR`, `ALL_ARTICLES`, `AUTO_SPLIT_DISABLED`, `STORY_CLOSED`이면 기사에 `splitRejected` 표시를 남긴다.
  - `STORY_MERGED`와 `NOT_IN_STORY`에는 남기지 않는다. 그 기사는 놓여 있는 story의 초안을 기준으로 다시 판정받는다.
  - 한 기사가 이 두 사유의 거절을 두 번째로 받으면 표시를 남긴다. 사본의 소속이 story-service와 어긋난 채 남은 기사는 요청과 거절이 끝없이 되풀이된다.
- `splitRejected` 기사는 표시가 없는 기사와 한 묶음에 넣지 않는다. 이 묶음의 `NEW_STORY` 판정은 `DEVELOPMENT`로 다뤄 출력을 초안으로 저장한다.
  - 거절된 기사는 원 story의 알림으로 나간다. 다시 요청하면 같은 거절이 돌아와 그 기사가 끝내 알려지지 않는다.
  - prompt는 `NEW_STORY`로 판정해도 초안의 내용에 새 기사를 더한 요약을 내게 지시한다.
- 응답 반영은 `SPLIT_PENDING`인 기사만 바꾼다. 재전달된 응답과 이미 다른 경로로 옮겨진 기사는 건너뛴다.
- 거절은 기사의 requestId가 응답의 requestId와 같은 기사만 되돌린다. 다시 요청된 기사를 옛 요청의 거절이 풀지 못한다.
- `story.split`은 requestId와 무관하게 대상 `SPLIT_PENDING` 기사를 옮긴다. 운영자 분리가 보류 기사를 옮길 수 있다.
- 거절 반영은 `summaryDueAt`을 앞당길 수만 있다.
- 응답에 타임아웃을 두지 않는다. 기다리다 원 story의 알림으로 내면 늦게 온 분리가 그 기사를 새 story에서 다시 알린다.

### 실패마다 재시도, 축소, 제외를 따로 정한다

| 실패 | 처리 | 세는 곳 |
| --- | --- | --- |
| 시도한 후보 전부가 입력 탓 | 그 묶음을 다시 부르지 않고 `stepSize`를 줄인다 | 기사 한 건 묶음이면 그 기사의 연속 실패 |
| 입력 넘침(`LLM_INPUT_TOO_LARGE`) | `stepSize`를 줄인다. 기사 한 건에서도 나면 그 모델을 hold한다 | 세지 않는다 |
| 출력 잘림(`LLM_OUTPUT_TRUNCATED`) | 일시 실패로 다룬다 | 세지 않는다 |
| 제공자 일시 실패, 호출할 수 있는 모델 없음 | claim을 반납하고 `retryAfter`로 미룬다 | 세지 않는다 |
| story CAS 경합 | LLM 없이 저장만 재시도한다 | 세지 않는다 |
| claim 상실 | 그 step의 결과를 버린다 | 세지 않는다 |

- `stepSize`는 `max-articles-per-llm-call`에서 시작해 실패마다 절반(정수 나눗셈, 최소 1)으로 준다.
- step이 성공하면 `stepSize`는 처음 값으로 돌아간다.
- `stepSize`는 라운드에 저장한다. claim이 바뀌어도 줄어든 크기에서 잇는다.
- `LLM_INPUT_TOO_LARGE`는 413 응답과 잘림 의심이다. 귀속은 `BUDGET`이고 transient가 아니다.
  - `INPUT`이 아니므로 기사 탓으로 세지 않는다.
  - `MODEL`이 아니므로 묶음 하나의 넘침으로 모델이 hold되지 않는다.
  - transient가 아니므로 서킷 표본에 들어가지 않는다. 한 입력은 다시 실패하므로 표본에 넣으면 축소하는 동안 서킷이 열린다.
- `LLM_OUTPUT_TRUNCATED`는 `finish_reason`이 `length`인 응답이다. 귀속은 `MODEL`이고 transient다. 잘린 JSON이 응답 계약 위반으로 분류되면 기사 탓으로 세어진다.
- 기사 한 건에서도 입력이 넘치면 모델의 예산 선언이나 서버의 컨텍스트 설정이 틀린 것이다. story가 아니라 모델을 hold하고, 대기 시간은 가드의 `hold.reprobe-after`다.
- step 출력에서 초안을 만드는 검증의 `IllegalArgumentException`은 입력 탓이다. 저장과 상태 전이의 예외는 입력 탓으로 세지 않는다.
- 일시 실패의 backoff는 1m에서 시작해 2배씩 10m까지다. 가드의 cooldown보다 빨리 다시 집어도 호출이 나가지 않는다.

### 입력 탓 실패는 기사 한 건까지 좁혀 그 기사만 제외한다

- 기사 한 건만 넣은 호출이 `single-failure-threshold`회 연속 입력 탓으로 실패하면 그 기사를 `EXCLUDED`로 둔다. 값은 3이다.
- 제외된 기사는 요약에 실리지 않고 워터마크가 지나간다. 구독자에게 알리지 않는다.
- 한 라운드의 제외가 `max-per-round`건인 상태에서 제외 대상이 또 나오면 그 기사를 제외하지 않고 story를 격리한다. 값은 3이다.
  - 단독 호출에도 초안이 실리므로 초안이나 모델이 원인이면 기사가 줄줄이 실패한다.
- 자동으로 제외했고 알리지 않은 기사의 목록은 라운드가 아니라 story에 둔다. 라운드가 버려져도 남고, 다음에 닫히는 라운드나 격리 전이가 이벤트에 싣고 비운다.
- 알리지 않은 제외 목록이 남은 채 미요약이 0건이 되는 전이는 그 트랜잭션에서 제외 이벤트를 쓴다. 미요약이 없으면 다음 라운드가 열리지 않는다.
- 수동 제외는 알리지 않는다. 관리자가 한 일이다.
- 격리는 story 문서의 상태다(`quarantinedAt`). 격리 전이는 `summaryDueAt`을 비우므로 워커의 조회에 잡히지 않는다.
- 격리 전이는 초안과 라운드를 버린다. 그때까지의 제외는 유지하고 격리 알림에 싣는다.
- `ai_story_quarantines`는 이력과 상세의 기록이고 격리마다 새 기록을 만든다.
- 격리 기록은 후보별 시도(모델, 실패 코드, HTTP 상태, 응답 앞부분)와 닫힌 사유를 담는다.
- 격리 중에도 기사는 기록된다.
- 해제는 격리를 풀고 `summaryDueAt`을 다시 계산하는 한 트랜잭션이다. 해제 뒤에는 새 라운드로 시작한다.
- 제외와 격리는 관리자가 판단한다. 자동 해제와 자동 복구는 두지 않는다.

### 운영 API

| 동작 | 경로 |
| --- | --- |
| 격리 목록, 상세 | `GET /internal/ai/story-quarantines`, `GET /internal/ai/story-quarantines/{storyId}` |
| 격리 해제 | `POST /internal/ai/story-quarantines/{storyId}/release` |
| 제외 기사 목록 | `GET /internal/ai/story-articles?status=EXCLUDED` |
| 기사 복구 | `POST /internal/ai/story-articles/{newsId}/restore` |
| 기사 수동 제외 | `POST /internal/ai/story-articles/{newsId}/exclude` |
| 제외 확인 | `POST /internal/ai/story-articles/{newsId}/acknowledge` |

- 복구는 기사에 새 `seq`를 주어 미요약으로 되돌린다. 원래 `seq`는 워터마크 아래라 그대로는 다시 실리지 않는다.
- 흡수된 story의 기사를 복구할 때는 `mergedInto`를 끝까지 따라간 story에서 `seq`를 준다.
- 수동 제외는 묶음에서만 실패해 격리된 story의 원인 기사를 관리자가 직접 빼는 수단이다.
- 확인은 복구하지 않기로 한 제외 건을 미처리 집계에서 내린다.
- 목록은 페이지로 읽는다.

### 발행 계약

| 이벤트 | topic | 발행 조건 |
| --- | --- | --- |
| `AiSummaryCreatedEvent` | `ai.summary.created` | 버전의 종류가 `DEVELOPMENT` |
| `AiStorySplitRequestedEvent` | `ai.story.split-requested` | `NEW_STORY` step의 저장 |
| `AiStoryQuarantinedEvent` | `ai.story.quarantined` | story 격리 전이 |
| `AiStoryArticlesExcludedEvent` | `ai.story.articles-excluded` | 알리지 않은 제외 기사가 있는 story의 라운드가 격리 없이 닫히거나, 미요약이 0건이 되거나, 흡수됨 |

- key는 모두 storyId다.
- `AiSummaryCreatedEvent`는 schemaVersion 2다. 필드가 그대로이고 소비자가 `developmentKind`로 분기하지 않는다.
- 제외 이벤트는 기사마다가 아니라 전이마다 하나다. 라운드 밖에서 쓰는 제외 이벤트는 `cutSeq` 자리에 그 story의 `lastSeq`를 싣는다.
- 제외 이벤트의 필드는 storyId, cutSeq, keywords, 기사 목록(newsId, 제목, 출처, URL, 사유, 시각, 후보별 시도), 미요약 수, 발생 시각이다.
- 라운드가 격리로 끝나면 제외 이벤트를 따로 내지 않고 격리 이벤트에 제외 기사를 싣는다.
- 격리 이벤트는 키워드, 대상 기사, 후보별 시도, 미요약 수와 가장 오래된 미요약 시각을 싣는다.
- 응답 본문 앞부분은 이벤트에 싣지 않는다. 기사 본문이 섞일 수 있어 ai-service에 저장하고 운영 API로 본다.
- 이벤트는 그 상태 전이의 트랜잭션에서 outbox 행을 남긴다. 저장 쪽에 발행을 끄는 설정은 없다.
- 발행을 멈추려면 relay(`kachi.ai.outbox.relay.enabled`)를 끈다. 행은 PENDING으로 쌓이고 켜면 발행된다(ADR 023·035).
- collector-service, story-service, ai-service의 outbox relay는 재시도할 수 있는 실패를 상한 없이 backoff한다. DEAD는 다시 발행해도 실패가 그대로인 행만 받는다.
  - 횟수 상한이 있으면 broker가 몇 분 멈춘 동안의 기사 이벤트가 DEAD가 되고, 운영자가 되살릴 때까지 그 기사는 알림에 실리지 않는다.

### 지표와 경보

구독자에게 알리지 않는 경우는 `NO_CHANGE` 라운드, 제외된 기사, 격리된 story의 기사, 분리 응답을 기다리는 기사 넷이다.
제외와 격리는 이벤트로 관리자에게 알리고(ADR 035), 처리되지 않은 건은 지표와 경보로 드러낸다.

- ai-service는 Prometheus registry로 지표를 낸다. 태그에 storyId를 넣지 않는다.
- 본문이 같아 `NO_CHANGE`로 내린 버전은 `NO_CHANGE` 버전으로 세어진다. 요약 생성 로그가 LLM의 판정을 `judgedKind`로 남기고, 버전의 종류가 `NO_CHANGE`이고 `judgedKind`가 `DEVELOPMENT`인 줄이 내린 버전이다.
- 미처리 건의 gauge는 주기 작업이 계산한 마지막 값을 읽는다(ADR 019의 규칙).
- 경보는 Grafana alerting으로 내고 수신처는 kachi 발송 경로를 거치지 않는 webhook이다. 경보가 감시하는 대상에 그 경로가 들어 있다.
- 미처리 건의 재알림은 경보의 반복 간격이 맡는다. 앱 안에 재알림 실행기를 두지 않는다.

| 지표 | 뜻 |
| --- | --- |
| `kachi.ai.story.summary.versions{kind}`, `.steps{kind}` | 버전 기준과 step 기준의 종류 분포. step 기준 `NEW_STORY` 비율이 story-service 임계값 조정의 근거다 |
| `kachi.ai.story.split.requested`, `.split.resolved{outcome,reason}` | 분리 요청 수, 수락과 거절의 사유별 수 |
| `kachi.ai.story.split.pending.count`, `.split.pending.oldest.age` | 응답을 기다리는 기사 수와 가장 오래된 나이 |
| `kachi.ai.story.summary.step.articles` | step당 기사 수 |
| `kachi.ai.story.summary.round.restarts{reason}` | 초안을 버린 수 |
| `kachi.ai.story.summary.due.lag` | 가장 오래된 `summaryDueAt`의 경과 시간 |
| `kachi.ai.story.pending.oldest.age` | 가장 오래된 미요약의 나이 |
| `kachi.ai.story.quarantine.count`, `.oldest.age`, `.pending.articles` | 격리 story 수, 가장 오래된 격리의 나이, 격리에 묶인 미요약 수 |
| `kachi.ai.story.articles.excluded{reason}`, `.excluded.unreviewed`, `.unreviewed.oldest.age` | 제외 수, 확인되지 않은 제외 수와 가장 오래된 나이 |
| `kachi.ai.story.articles.duplicated{other_story}` | 중복으로 버린 기사 수 |
| `kachi.ai.llm.input.tokens{model,use}`, `kachi.ai.llm.tokens.per.char{model}` | 실제 입력 token과 글자당 token 비율 |
| `kachi.ai.llm.input.truncated{model}`, `.usage.unknown{model}`, `.model.hold{model}` | 잘림 의심, usage 없음, 모델 hold |
| `kachi.ai.outbox.pending.oldest.age`, `.dead.count` | outbox의 가장 오래된 대기 나이, DEAD 수 |
| `kachi.ai.story.consumer.lag{topic}`, `.retry.oldest.age{topic}`, `.dlt{topic}` | 소비 그룹의 lag 건수, 재시도 중인 레코드의 나이, DLT로 보낸 수 |

| 경보 | 조건 | 근거 |
| --- | --- | --- |
| 요약 지연 | `due.lag` 10m 초과가 10m 지속 | `min-interval`의 3분의 1 |
| 미요약 방치 | `pending.oldest.age` 90m 초과 | `max-wait` + `min-interval` |
| 격리 미처리, 제외 미확인 | 가장 오래된 나이 24h 초과, 24h마다 반복 | story가 닫히는 48h의 절반 |
| 발행 고장 | `dead.count` 0 초과 또는 대기 나이 5m 초과 | relay 주기 5s |
| 분리 응답 지연 | `split.pending.oldest.age` 10m 초과 | 요청과 응답은 Kafka 왕복과 임베딩 평균 계산이다 |
| 모델 결함 | `model.hold` 0 초과, `input.truncated` 증가, `usage.unknown` 15m 지속 | 한 건도 정상이 아니다 |
| 소비 정지 | `retry.oldest.age` 5m 초과, `dlt` 증가, 지표 값 없음 5m 지속 | 소비가 멈추면 기사가 기록되지 않아 `due.lag`가 오르지 않는다 |

경보의 임계값은 측정으로 정한 값이 아니다. 근거 열의 설정이 바뀌면 함께 바꾼다.

- collector-service와 story-service의 outbox도 가장 오래된 대기 나이와 DEAD 수를 지표로 내고 발행 고장 경보의 대상이다.
- 지표 값이 없는 것도 경보 조건이다. 소비자 프로세스가 죽으면 지표 자체가 사라진다.

### 설정값

| 설정 | 값 | 조정 기준 |
| --- | --- | --- |
| `min-new-articles`, `min-interval`, `max-wait` | 3, 30m, 60m | 한 story의 알림 빈도와 지연에 대한 제품 판단 |
| `max-articles-per-llm-call` | 20 | 후속 절의 측정 |
| `exclusion.single-failure-threshold`, `exclusion.max-per-round` | 3, 3 | 복구 API로 되돌린 제외의 비율 |
| 건수 불일치 재시작 한도 | 3 | `round.restarts`의 발생 수 |
| 일시 실패 backoff | 1m에서 2배씩 10m까지 | 가드의 cooldown(60s, 최대 10m) |
| `worker.poll-delay`, `worker.concurrency` | 5s, 1 | 후속 절의 동시 호출 측정 |
| `worker.claim-lease`, `worker.max-claim-duration`, `worker.max-steps-per-claim` | 5m, 5m, 20 | 후보 timeout의 합(150s)과 호출당 소요 시간 |

값은 모두 측정으로 정한 것이 아니다.

## 검토한 대안

- **미요약을 간격 없이 연속 버전으로 처리**: 미요약 1,150건이 버전 23개와 알림 23통이 된다.
- **누적 기사 id 목록을 버전마다 저장**: 큰 story에서 버전마다 목록이 반복 저장되고, 범위 방식에서는 비교할 일이 없다.
- **라운드 상태를 별도 컬렉션에 저장**: step 저장과 claim이 문서 둘의 트랜잭션이 된다.
- **병합이 흡수한 story의 사본을 기다림**: 분리로 생긴 story는 attach 없이 생기므로 그 story를 대상으로 한 병합이 끝나지 않는다.
- **`AiSummaryCreatedEvent`의 schemaVersion을 3으로**: 필드가 그대로라 소비자가 얻는 것이 없고 배포 순서만 생긴다.
- **`NEW_STORY` 기사를 원 story의 알림으로 발행**: 과병합이 고쳐지지 않는다. 다른 사건의 기사가 계속 원 story에 붙고 구독자는 섞인 요약을 받는다. 운영자 분리는 상시 수단이 아니다.
- **분리 응답에 타임아웃을 두고 원 story로 발행**: 늦게 온 분리가 같은 기사를 새 story에서 다시 알린다.
- **Alertmanager**: 규칙 평가가 Grafana 가동에 묶이지 않지만 컨테이너가 하나 는다. Grafana가 죽으면 경보도 멈추는 것은 받아들인다.
- **본문과 제목이 모두 같을 때만 `NO_CHANGE`로 내림**: 본문이 같고 제목만 다른 버전이 그대로 알려진다. 구독자는 제목만 다른 알림을 같은 본문으로 다시 받는다.
- **공백·문장부호를 정규화하거나 유사도로 비교**: 내용이 다른 본문을 같은 것으로 내리면 알림이 사라진다. 글자 일치는 같은 본문을 놓칠 수는 있어도 다른 본문을 내리지 않는다. 유사도 임계값을 정할 측정이 없다.
- **종류와 무관한 최신 버전의 본문과 비교**: 조회가 늘지 않지만 최신 버전이 `NO_CHANGE`나 `NEW_STORY`이면 발행된 적 없는 본문과 같다는 이유로 내린다. 2026-12-05 가동에서 3건이 그렇게 내려간다.
- **본문이 같아 내린 버전을 따로 세는 지표**: 알리지 않는 경우로는 `NO_CHANGE` 버전에 든다. LLM의 판정과 갈린 건수는 로그의 `judgedKind`로 센다.

## 트레이드오프

- 사본은 이벤트가 실어 온 값만 안다. story-service가 story를 닫아도 ai-service의 사본에는 반영되지 않는다.
- 미요약이 `min-new-articles` 이상 쌓인 story는 마지막 버전에서 `min-interval` 뒤, 그 미만인 story는 `max-wait` 뒤에 라운드가 열린다. 버전까지의 지연은 여기에 step 수만큼의 호출 시간이 더해진다.
- 여러 step으로 접은 요약은 앞 묶음의 내용이 초안을 거치며 줄어든다. 3~5문장 출력에 남는 정도는 측정이 없다.
- `NEW_STORY` 기사의 알림은 story-service의 응답과 새 story의 첫 버전만큼 늦어진다.
- 한 묶음에 두 사건이 섞이면 분리되지 않고 원 story의 요약에 함께 실린다. 기사별 판정은 LLM 출력 계약을 키우고, 로컬 모델의 정확도를 확인하지 못했다.
- story-service가 응답하지 못하는 동안 `SPLIT_PENDING` 기사는 알려지지 않는다. 유실은 없고 나이 경보로 드러난다.
- 워터마크 방식에서 누락을 잡는 방어는 확정 전 건수 검증 하나다.
- 흡수된 story와 격리된 story의 초안은 버려진다. 누락은 아니고 호출이 낭비된다.
- 병합으로 열린 story의 첫 버전에는 직전 요약이 없다. 흡수된 story에서 이미 알린 내용과 이어지지 않는 요약이 된다.
- 분리 뒤에도 워터마크 이하 기사의 사본은 원 story에 남아 story-service의 소속과 다르다.
- 후보가 하나인 프로파일에서는 모델 하나의 거절이 곧 후보 전부의 거절이다. 모델의 형식 오류가 기사 탓으로 세어질 수 있고, 막는 장치는 단독 호출 연속 실패 수와 복구 API다.
- 버전 번호는 `NO_CHANGE` 버전도 쓰므로 발행된 번호는 연속이 아닐 수 있다.
- 본문이 같고 제목만 바뀐 버전은 알리지 않는다. 가장 최근 `DEVELOPMENT` 버전과 본문이 같은 `DEVELOPMENT` 판정 가운데 제목이 다른 것은 2026-12-05 가동에서 51건 중 24건, 2026-12-06 가동에서 84건 중 39건이다.
- 비교 기준은 outbox에 이벤트를 남긴 버전이다. 그 이벤트의 발송이 끝내 실패해도 같은 본문은 다시 알리지 않는다.
- 본문이 같아 내린 버전에 가장 최근 `DEVELOPMENT` 버전에 없던 키워드가 붙어 있으면 그 키워드만 구독한 사람은 받지 못한다(51건 중 1건, 84건 중 5건).
- 문장부호나 공백만 다른 본문(2건, 4건)과 유사도 0.95 이상인 본문(8건, 14건)은 `DEVELOPMENT`로 남는다.
- LLM이 받는 직전 요약과 비교 기준이 다를 수 있다. `NO_CHANGE` 버전의 본문을 그대로 되돌려 준 `DEVELOPMENT` 판정은 발행된다(3건, 0건).
- 재전달과 backoff에 상한이 없으므로 제공자나 저장소가 오래 멈추면 처리가 그 자리에서 멈춘다. 유실은 없고 lag와 `due.lag`로 드러난다.

## 운영 제약

- Ollama 서버의 컨텍스트는 `OLLAMA_CONTEXT_LENGTH`로 모델의 선언값에 맞춘다. OpenAI 호환 경로는 요청으로 컨텍스트를 지정하지 못한다.
- 분리 대상 기사의 attach가 story-service outbox의 DEAD나 `ai.story.dlt`에 있으면 그 분리 레코드는 attach가 복구될 때까지 재전달된다. `story.split`의 그 파티션이 멈추고 소비 정지 경보로 드러난다.
- 분리 요청이 story-service의 DLT에 가면 그 기사는 `SPLIT_PENDING`으로 남는다. 분리 응답 지연 경보로 드러나고, 원인을 고친 뒤 다시 발행한다.
- 계약 위반으로 DLT에 간 attach는 다시 발행해도 실패한다. 원인을 고쳐 배포한 뒤 다시 발행한다.
- 저장 형식이 다른 데이터는 이행하지 않는다. `./scripts/cycle.sh reset`으로 지우고 다시 만든다.

## 후속

- ADR 035: notification-routing의 요약·격리·제외 이벤트 소비와 멱등.
- `OLLAMA_QWEN3_9B`의 컨텍스트, `max-input-tokens`, 글자당 token 계수(채우기용 상한, 잘림 판정용 하한)는 다음 측정으로 정한다.
  - OpenAI 호환 응답에 usage가 실리는지.
  - 기사 없이 호출한 `prompt_tokens`(고정 오버헤드)와 실제 기사 표본의 글자당 token 비율.
  - 입력 token 4k·8k·16k에서의 응답 시간. 예산을 가득 채운 입력의 p99가 `slow-after` 이하여야 한다.
  - 컨텍스트를 넘긴 입력에서의 응답과 `prompt_tokens`.
  - 동시 호출의 처리 한계. 워커의 동시 처리 수가 이 값으로 정해진다.
- `max-articles-per-llm-call`은 발췌 길이 분포와 묶음 크기(10·20·30·50)별 기사 사실 반영률, timeout 초과율로 조정한다.
- step 수에 따른 요약 품질을 잰다.
- 로컬 모델의 `NEW_STORY` 판정 정확도와 분리 수락률을 잰다.
- `min-interval` 30m은 측정으로 정한 값이 아니다. 운영 데이터로 다시 본다.
- 본문이 같아 `NO_CHANGE`로 내린 버전도 버전 확정 시각 기준으로 `min-interval`을 다시 센다. 내린 버전을 간격 계산에서 뺄지는 열린 항목이다.
- 기동 직후 한꺼번에 수집된 기사는 발행 순서와 무관하게 들어온다. 오래된 기사가 `DEVELOPMENT`로 알려지는 문제는 열린 항목이다.
- story-service의 과병합은 step 기준 `NEW_STORY` 비율과 분리 수락률로 잰다. 한 묶음에 섞인 사건을 나누는 기사별 판정은 열린 항목이다.

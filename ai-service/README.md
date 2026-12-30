# ai-service

LLM 기반 키워드 확장과 story 요약을 담당하는 서비스다.

구현된 흐름은 셋이다.

- 활성 키워드 또는 요청 키워드 기준 관련 검색어를 생성하는 키워드 확장
- `story-service`가 발행한 story 이벤트를 받아 story와 기사의 사본을 기록하는 소비([story 이벤트 소비](#story-이벤트-소비))
- 사본만 읽어 story 단위로 버전을 쌓는 요약([story 요약](#story-요약))

## 설계 기준

`ai-service`는 Hexagonal Architecture를 따른다.

```text
Scheduler 또는 운영 API
  -> AiExecutionExecutor
      -> ExpandKeywordsUseCase
          -> KeywordReaderPort
              -> user-service internal active keywords API
          -> LlmProviderPort
              -> 용도별 후보 모델 (OpenAI chat completions 규격)
          -> KeywordExpansionPersistencePort / AiRunPersistencePort
              -> MongoDB
```

story 이벤트를 소비하는 경로는 [story 이벤트 소비](#story-이벤트-소비) 절에, 요약하는 경로는 [story 요약](#story-요약) 절에 있다.

WebFlux와 reactive MongoDB를 쓴다.
LLM 호출은 외부 I/O가 많고 timeout, retry, rate limit 대응이 필요하므로 MVC보다 WebFlux 구성이 더 적합하다.

## 구현 범위

- `KeywordExpansion`, `StorySummary`, `AiRun` 도메인 모델
- 키워드 확장, story 요약 조회와 격리, outbox, LLM 모델 상태의 운영 API
- 단일 인스턴스 기준 중복 실행 방지
- MongoDB 기반 확장 결과, 요약 결과, 실행 기록 저장
- LLM provider adapter
- user-service 활성 키워드 조회 client
- story 이벤트 소비, story 요약과 격리
- outbox 기반 이벤트 발행

## Scheduler

키워드 확장은 `kachi.ai.scheduler.keyword-expansion`으로 켠다. 기본 주기는 24h이고 기본값은 `false`다. local 프로필만 켠다.

실행 중인 같은 AI 작업이 있으면 이번 tick은 건너뛰고 로그만 남긴다.

실행 lock의 범위는 키워드 확장이 `CLUSTER`, outbox relay가 `INSTANCE`다. 구현은 in-memory라 단일 인스턴스 전제다.

## story 이벤트 소비

story-service가 발행한 이벤트를 소비해 story와 기사의 사본을 만든다. 소비자는 LLM을 부르지 않는다.

```text
story.article.attached -> StoryArticleAttachedKafkaListener
  -> RecordStoryArticleUseCase: 기사 사본을 story별 일련번호로 기록, 요약 예정 시각 계산(새 키워드 없이 같은 제목이 이미 있는 기사는 기록만)
story.merged -> StoryMergedKafkaListener
  -> ApplyStoryMergeUseCase: 흡수된 story의 미요약 기사를 흡수한 story로 이동, 병합 뒤의 스냅샷 반영
story.split -> StorySplitKafkaListener
  -> ApplyStorySplitUseCase: 알리지 않은 기사를 새 story로 이동, 분리 뒤 두 story의 스냅샷 반영
story.split-rejected -> StorySplitRejectedKafkaListener
  -> RejectStorySplitUseCase: 응답을 기다리던 기사를 놓인 story의 미요약 기사로 되돌림
```

소비 설정은 `kachi.ai.consumer` 아래에 있다.

| 키 | 기본값 |
| --- | --- |
| `group-id` | `ai-service` |
| `auto-offset-reset` | `earliest` |
| `max-poll-records` | `10` |

읽을 수 없는 메시지와 서로를 흡수한 story의 병합 메시지는 `ai.story.dlt`로 보낸다.
그 밖의 실패는 같은 offset을 backoff(1s에서 2배씩 30s까지)로 다시 처리한다.

## story 요약

요약할 시각이 된 story를 워커가 하나씩 맡아 미요약 기사를 묶음으로 나눠 요약한다. 여러 인스턴스가 같은 story를 함께 맡지 않는다.

```text
StorySummaryWorkerScheduler (poll-delay마다)
  -> StorySummaryWorker: 빈 자리만큼 시작
      -> SummarizeDueStoryUseCase
          -> 요약할 시각이 가장 이른 story를 맡음
          -> 묶음마다 LLM 호출, 초안 저장
              다른 사건으로 판정된 기사: 분리 요청(`ai.story.split-requested`)
              거듭 실패한 기사: 요약에서 제외(`ai.story.articles-excluded`)
              제외 상한을 넘은 story: 격리(`ai.story.quarantined`)
          -> 모두 읽으면 요약 버전 저장(`ai.summary.created`)
```

LLM이나 저장소의 일시 실패는 초안을 둔 채 미루고 `worker.retry` 간격으로 다시 시도한다.
워커가 멈추면 `worker.claim-lease`가 지난 뒤 다른 워커가 저장된 초안부터 잇는다.
격리된 story는 관리자가 해제할 때까지 요약하지 않는다.

요약할 시각, 묶음의 크기, 워커는 `kachi.ai.story-summary`로 정한다.

| 키 | 뜻 | 기본값 |
| --- | --- | --- |
| `min-new-articles` | 대기 상한을 기다리지 않고 요약하는 미요약 기사 수 | `3` |
| `min-interval` | 버전 사이의 최소 간격 | `30m` |
| `first-max-wait` | 첫 버전의 대기 상한 | `10m` |
| `max-wait` | 다음 버전의 대기 상한 | `60m` |
| `max-articles-per-llm-call` | LLM 호출 한 번에 넣는 기사 수의 상한 | `20` |
| `exclusion.single-failure-threshold` | 기사 한 건만 넣은 호출이 연속으로 입력 탓 실패를 하면 그 기사를 제외하는 횟수 | `3` |
| `exclusion.max-per-round` | 한 라운드가 제외할 수 있는 기사 수. 상한에 닿은 뒤 또 실패하면 story를 격리한다 | `3` |
| `max-consecutive-restarts` | 기사 수가 어긋난 라운드가 연속으로 나오면 story를 격리하는 횟수 | `3` |
| `worker.enabled` | 요약 워커를 켤지 | `true` |
| `worker.poll-delay` | 요약할 story를 찾는 주기 | `5s` |
| `worker.initial-delay` | 기동 뒤 첫 주기까지의 시간 | `15s` |
| `worker.concurrency` | 인스턴스 하나가 함께 요약하는 story 수 | `1` |
| `worker.claim-lease` | 진행이 없으면 다른 워커가 이어 맡기까지의 시간. `STORY_SUMMARY` 후보의 `timeout`을 모두 더한 값보다 길어야 한다 | `5m` |
| `worker.max-claim-duration` | story 하나를 이어서 진행하는 시간의 상한. `claim-lease`와 같은 하한을 갖는다 | `5m` |
| `worker.max-steps-per-claim` | story 하나를 이어서 진행하는 걸음 수의 상한. 넘으면 남은 요약을 다음 차례로 넘긴다 | `20` |
| `worker.shutdown-grace` | 종료할 때 진행 중인 요약을 기다리는 시간. `spring.lifecycle.timeout-per-shutdown-phase`(30s)보다 짧아야 한다 | `20s` |
| `worker.retry.base-delay` / `worker.retry.max-delay` | 일시 실패한 story를 다시 시도하는 첫 간격과 상한 | `1m` / `10m` |

## 이벤트 발행

outbox에 기록된 이벤트는 relay가 Kafka topic으로 내보낸다.
outbox 행 하나가 레코드 하나다. topic은 행의 eventType이 고르고, value는 기록 시점의 계약 JSON이다.
key는 storyId다.
계약 타입은 `ai-contract` 모듈에 있다.

| eventType | topic | 계약 |
| --- | --- | --- |
| `SUMMARY_CREATED` | `ai.summary.created` | `AiSummaryCreatedEvent`(schemaVersion 2) |
| `STORY_SPLIT_REQUESTED` | `ai.story.split-requested` | `AiStorySplitRequestedEvent`(schemaVersion 2) |
| `STORY_QUARANTINED` | `ai.story.quarantined` | `AiStoryQuarantinedEvent`(schemaVersion 2) |
| `STORY_ARTICLES_EXCLUDED` | `ai.story.articles-excluded` | `AiStoryArticlesExcludedEvent`(schemaVersion 1) |

outbox 행은 요약 버전이나 격리 전이와 같은 트랜잭션에서 쓴다.

발행 스위치는 둘이다.

| 키 | 뜻 | 기본값 |
| --- | --- | --- |
| `kachi.ai.outbox.relay.enabled` | outbox를 읽어 발행 포트로 넘기는 relay | `true` |
| `kachi.ai.events.enabled` | Kafka 발행 어댑터 | `true` |

relay만 켜고 어댑터가 없으면 기동에 실패한다. local은 둘 다 켜고 test 프로파일은 둘 다 `false`다.
relay를 끈 동안 행은 `PENDING`으로 쌓이고, relay를 켜면 발행된다.
`PUBLISHING`인 채로 `kachi.ai.outbox.relay.publishing-visibility-timeout`(기본 60s)을 넘긴 행은 다음 relay 실행이 실패로 기록하고 재시도 대상으로 돌린다. producer의 `max.block.ms`와 `delivery.timeout.ms`의 합(15s)은 이 값보다 짧게 둔다.
이 서비스는 topic을 선언하지 않는다. local에서는 broker가 첫 발행 때 topic을 자동으로 만든다.
누가 어떤 채널로 받는지는 이 서비스가 모른다. 요약을 알림으로 fan-out하는 일은 notification-service의 routing이 한다.

## LLM

LLM 호출의 단위는 모델이다. 어느 회사의 어느 모델을 어느 용도에 쓰는지는 `domain/llm`의 enum이 정하고, 주소·키·시간·후보 순서만 yaml이 정한다.

| enum | 뜻 | 상수 |
| --- | --- | --- |
| `LlmApi` | 요청·응답 규격. 전송 client 하나가 규격 하나를 맡는다 | `OPENAI_CHAT_COMPLETIONS` |
| `LlmProvider` | 한 계정으로 부르는 회사 | `GROQ`, `MISTRAL`, `OLLAMA`, `OPENROUTER`, `TOGETHER`, `CEREBRAS`, `MOONSHOT` |
| `LlmModel` | 한 제공자의 모델 하나. wire id와 요청 옵션을 함께 갖는다 | `GROQ_QWEN3_27B`, `MISTRAL_SMALL_2603`, `OLLAMA_QWEN3_9B` |
| `LlmUse` | 호출 용도. 용도마다 후보 순서가 따로 있다 | `STORY_SUMMARY`, `KEYWORD_EXPANSION` |

`LlmModel` 상수는 실호출 검증을 통과한 것만 둔다.
`-latest` 같은 이동 alias는 쓰지 않는다. 어느 날 다른 모델이 응답해도 알 길이 없기 때문이다.
Ollama tag는 이동 alias지만 digest 고정 호출이 확인되지 않아 예외로 두고, 실호출 검증이 digest를 보고에 남긴다.

yaml은 `kachi.ai.llm` 아래에 있다.

| 키 | 내용 |
| --- | --- |
| `providers.<PROVIDER>` | `base-url`, `api-key`(`${GROQ_API_KEY:}` 같은 자리표시), `billing`(`free-tier`·`metered`·`subscription`·`self-hosted`), `connect-timeout` |
| `models.<MODEL>` | `timeout`(응답 전체), `slow-after`(서킷의 slow call 판정), `max-input-tokens`(한 번에 보낼 입력 token 수), `tokens-per-char-min`과 `tokens-per-char-max`(글자당 token 수의 하한과 상한). 모두 필수다 |
| `uses.<USE>.candidates` | 시도할 모델의 순서. 여기 없는 모델은 클라이언트도 서킷도 만들지 않는다 |
| `guard.circuit-breaker` | 모델 전체가 공유하는 서킷 설정 |
| `guard.cooldown` | 429를 받은 모델이 쉬는 시간. Retry-After가 있으면 그 값(상한 `max`) |
| `guard.hold` | 404를 받거나 기사 한 건도 입력이 넘친 모델, 401·402·403을 받은 제공자를 후보에서 빼는 시간 |

프로파일마다 후보가 다르다.

| 프로파일 | 후보 | 비고 |
| --- | --- | --- |
| 기본(`application.yaml`) | `GROQ_QWEN3_27B` -> `MISTRAL_SMALL_2603` | `GROQ_API_KEY`·`MISTRAL_API_KEY`가 있어야 뜬다 |
| `local` | `OLLAMA_QWEN3_9B` | 같은 머신의 Ollama. 키가 없고 `ollama pull qwen3.5:9b`가 먼저다 |
| `test` | `OLLAMA_QWEN3_9B` | 주소가 테스트 stub이다 |

env로 덮을 때는 Spring relaxed binding 이름을 쓴다. Ollama가 다른 머신에 있으면 `KACHI_AI_LLM_PROVIDERS_OLLAMA_BASEURL`이다.
`max-input-tokens`에 출력 1,024 token과 채팅 형식의 token을 더한 크기가 서버의 컨텍스트를 넘지 않아야 한다. OpenAI 호환 API로는 컨텍스트를 지정하지 못하므로 Ollama는 `OLLAMA_CONTEXT_LENGTH=32768`로 띄운다([docs/user-intervention.md](../docs/user-intervention.md) 12번).
요약 후보의 `max-input-tokens`에 가장 긴 직전 요약과 기사 한 건이 들어가지 않으면 기동에 실패한다.
세 값의 근거는 `OLLAMA_QWEN3_9B`의 [입력 token 예산 측정](../experiments/summary-token-budget/README.md)이다. `GROQ_QWEN3_27B`와 `MISTRAL_SMALL_2603`의 값은 실호출로 확인하지 않았고, 확인 절차는 [docs/user-intervention.md](../docs/user-intervention.md) 4번이다.

api-key 검증은 후보에 오른 제공자에만 건다. 정의만 있는 클라우드 제공자 때문에 local이 뜨지 못하면 안 되기 때문이다.

실패는 책임(입력 탓·입력의 양 탓·모델 탓·제공자 탓)과 지속(transient 여부) 두 축으로 가른다. 모델 탓은 그 모델을, 제공자 탓은 그 제공자의 모델 전부를 후보에서 빼고 다음 후보로 간다.
후보 전부가 입력 탓으로 실패할 때만 묶음을 줄이거나 기사를 제외한다. 모델 상태는 아래 [API](#api)의 모델 상태 조회로 본다.

## 제외 범위

- 사용자별 개인화 프롬프트
- 장기 이력 조회
- 알림 발송
- embedding/vector search
- 분산 lock
- provider별 상세 비용 최적화

`user-service`의 활성 키워드 internal API는 사용자 정보를 주지 않는다.
키워드 확장의 단위는 사용자가 아니라 키워드다.

## API

HTTP API는 `/api/v1` prefix를 사용한다.

모두 관리자가 부르는 운영 API다. `Authorization: Bearer <access token>`에 관리자로 로그인해 받은 토큰을 넣는다.

| 요청 | 응답 |
| --- | --- |
| 토큰이 없거나 유효하지 않음 | `401 ACCESS_TOKEN_REQUIRED` |
| 관리자의 토큰이 아님 | `403` |
| 토큰을 확인할 공개 키를 user-service에서 받지 못함 | `500` |

`403`에는 본문이 없다.

상태 확인(`/actuator/health`)과 지표(`/actuator/prometheus`)는 토큰 없이 부른다.

LLM 모델 상태 조회:

```http
GET /api/v1/admin/llm/models
```

어느 용도에든 후보로 오른 모델 전부의 차단 상태를 돌려준다.
서킷 상태와 failure rate·slow call rate, cooldown 종료 시각, hold 사유와 해제 시각, 제공자 계정의 과금 방식이 들어 있다.
`model`은 `LlmModel` 상수명이고 `provider`는 제공자 code다.
제공자·모델·용도의 정의는 `domain/llm`의 enum에 있고, 어느 모델을 쓰는지는 `application.yaml`의 `kachi.ai.llm.uses.*.candidates`다.

```json
{
  "success": true,
  "data": [
    {
      "model": "OLLAMA_QWEN3_9B",
      "provider": "ollama",
      "billing": "SELF_HOSTED",
      "circuitBreakerState": "CLOSED",
      "cooldownUntil": null,
      "holdReason": null,
      "holdUntil": null,
      "failureRate": -1.0,
      "slowCallRate": -1.0,
      "bufferedCalls": 0,
      "successfulCalls": 0,
      "failedCalls": 0,
      "notPermittedCalls": 0
    }
  ],
  "error": null
}
```

차단 해제:

```http
POST /api/v1/admin/llm/models/{model}/reset
```

그 모델의 서킷·cooldown·모델 hold를 풀고 제공자 hold도 함께 푼다. 운영자가 원인 해소를 확인했다는 뜻이다.
응답은 푼 뒤의 상태다.

실제 호출 확인(probe):

```http
POST /api/v1/admin/llm/models/{model}/probe
```

지정한 모델 하나에 키워드 확장 요청을 한 번 실제로 보내 응답 여부를 확인한다. 후보 순회를 거치지 않지만 차단 장치는 그대로 지난다.
차단 중이면 사유를 실어 502로 실패하고, 실패의 결과는 평소 호출과 같이 상태에 남는다.
`billing`이 `METERED`면 과금된 호출이다.

```json
{
  "success": true,
  "data": {
    "model": "GROQ_QWEN3_27B",
    "provider": "groq",
    "billing": "FREE_TIER",
    "requestedModel": "qwen/qwen3.8-27b",
    "servedModel": "qwen/qwen3.8-27b",
    "promptVersion": "keyword-expansion-v2",
    "latencyMillis": 812,
    "inputTokens": 100,
    "outputTokens": 20,
    "expandedKeywords": ["AI 반도체", "GPU", "데이터센터"]
  },
  "error": null
}
```

`{model}`이 상수명이 아니면 400, 상수지만 어느 용도의 후보도 아니면 404다.

키워드 확장 수동 실행:

```http
POST /api/v1/admin/ai/keyword-expansions
```

요청 body를 생략하거나 `keywords`가 비어 있으면 `user-service`의 활성 키워드를 조회한다.

```json
{
  "keywords": ["NVIDIA", "AI 반도체"],
  "maxExpansionsPerKeyword": 5
}
```

키워드 확장 수동 실행은 같은 작업이 이미 실행 중이면 `409 CONFLICT`, 실행 lock을 확인할 수 없으면 `503 SERVICE_UNAVAILABLE`을 반환한다.

story 요약 버전 조회:

```http
GET /api/v1/admin/ai/story-summaries?storyId={storyId}&limit={limit}
```

`limit`은 1 이상 100 이하이고 생략하면 20이다.
응답 항목에는 `version`, `developmentKind`, `fromSeq`·`throughSeq`(이 버전이 실은 기사의 일련번호 범위), `newArticleCount`(그 범위에서 실린 기사 수), `sourceNewsCount`(이 버전까지 누적 기사 수)가 들어 있다.

story 격리 조회와 해제:

```http
GET /api/v1/admin/ai/story-quarantines?status={QUARANTINED|RELEASED|MERGED}&size={size}&cursor={cursor}
GET /api/v1/admin/ai/story-quarantines/{storyId}
POST /api/v1/admin/ai/story-quarantines/{storyId}/release
```

목록은 최근에 격리한 순이다. `status`는 생략하면 `QUARANTINED`이고, `size`는 1 이상 100 이하이며 생략하면 20이다.
응답의 `nextCursor`를 `cursor`로 보내면 다음 페이지를 읽는다. 마지막 페이지의 `nextCursor`는 null이다.
상세는 story의 가장 최근 격리에 모델 후보별 시도, 원인 기사, 격리 전에 제외한 기사, 요약을 기다리는 기사 100건까지를 함께 싣는다. 격리한 적이 없는 story면 `404 STORY_QUARANTINE_NOT_FOUND`다.
story 하나에 격리한 횟수만큼 기록이 있다.
해제할 기록이 없으면 `404 STORY_QUARANTINE_NOT_FOUND`, 격리 상태가 아니면 `409 STORY_QUARANTINE_NOT_RELEASABLE`, 해제하는 동안 story가 계속 바뀌었으면 `409 STORY_CHANGED`다. `STORY_CHANGED`는 다시 요청한다.

제외한 기사 조회와 처리:

```http
GET /api/v1/admin/ai/story-articles?status=EXCLUDED&acknowledged={true|false}&size={size}&cursor={cursor}
POST /api/v1/admin/ai/story-articles/{newsId}/restore
POST /api/v1/admin/ai/story-articles/{newsId}/exclude
POST /api/v1/admin/ai/story-articles/{newsId}/acknowledge
```

목록은 최근에 제외한 순이고 `status=EXCLUDED`만 받는다. `acknowledged`를 생략하면 확인하지 않은 기사만 돌려준다. `size`와 `cursor`는 격리 목록과 같다.

| 동작 | 결과 | 할 수 없을 때 |
| --- | --- | --- |
| `restore` | 제외한 기사를 새 일련번호의 미요약 기사로 되돌린다. | 제외한 기사가 아니면 `409 STORY_ARTICLE_NOT_EXCLUDED` |
| `exclude` | 요약을 기다리는 기사를 뺀다. | 이미 요약했거나 빠져 있으면 `409 STORY_ARTICLE_NOT_EXCLUDABLE` |
| `acknowledge` | 제외를 되돌리지 않기로 표시한다. | 제외한 기사가 아니면 `409 STORY_ARTICLE_NOT_EXCLUDED` |

기사가 없으면 `404 STORY_ARTICLE_NOT_FOUND`, 처리하는 동안 story가 계속 바뀌었으면 `409 STORY_CHANGED`다.

outbox 조회와 복구:

```http
GET /api/v1/admin/ai/outboxes?status={status}&limit={limit}
POST /api/v1/admin/ai/outboxes/{outboxId}/recover
```

조회 기본값은 `status=DEAD`, `limit=50`이고 `limit`은 1 이상 500 이하다.
복구는 `DEAD` 행을 `PENDING`으로 되돌리고 발행은 relay가 한다. 행이 없으면 `404 NOT_FOUND`, `DEAD`가 아니면 `409 CONFLICT`다.

## 저장소

`ai-service`는 MongoDB를 사용한다. 요약 버전, story 상태, outbox를 한 트랜잭션으로 쓰므로 replica set 전제다.

저장 대상:

- `keyword_expansions`: 원본 키워드별 확장 키워드 결과
- `ai_runs`: 키워드 확장 실행 기록
- `stories`, `story_articles`: story-service 이벤트로 만든 story와 기사 사본. 기사는 `(storyId, seq)`가 unique다
- `story_summaries`: story 요약 버전. `(storyId, version)`이 unique다. 가장 최근 `DEVELOPMENT` 버전은 `(storyId, developmentKind, version)` index로 읽는다
- `ai_story_quarantines`: story를 격리한 기록. 격리할 때마다 하나다
- `ai_outbox`: 발행 대기 이벤트

MongoDB 문서에는 LLM provider, model, prompt version, token usage, 생성 시각을 남긴다.
프롬프트 전문은 운영상 필요해질 때 별도 보관 정책을 정하고 추가한다.

## 외부 연동

### user-service

활성 키워드 조회:

```text
GET {KACHI_USER_SERVICE_BASE_URL}/api/v1/internal/keywords/active
X-Internal-Token: {KACHI_SERVICE_TOKEN_AI}
```

관리자 토큰의 공개 키 조회:

```text
GET {KACHI_USER_SERVICE_BASE_URL}/.well-known/jwks.json
```

설정:

```yaml
kachi:
  ai:
    jwk-set:
      timeout: 3s
```

### story-service

`story.article.attached`·`story.merged`·`story.split`·`story.split-rejected`를 Kafka로 소비한다(계약은 `story-contract` 모듈).

## 실행

local 기본값:

```text
server.port=8083
spring.mongodb.uri=mongodb://localhost:27017/kachi_ai?replicaSet=rs0
KACHI_USER_SERVICE_BASE_URL=http://localhost:8080
kachi.ai.scheduler.keyword-expansion.enabled=true
kachi.ai.llm.uses.*.candidates=[OLLAMA_QWEN3_9B]
```

실행:

저장소 루트에서 실행한다.

```sh
./scripts/app.sh ai-service start
```

프로필은 셸의 `SPRING_PROFILES_ACTIVE`로 정한다(기본 `local`).

운영 API 호출(user-service가 떠 있어야 한다):

```sh
TOKEN="$(./scripts/admin-token.sh)"
curl -H @<(printf 'Authorization: Bearer %s' "$TOKEN") http://localhost:8083/api/v1/admin/llm/models
```

scheduler·outbox relay·이벤트 발행은 local에서도 켜져 있다. 끄고 띄우려면 환경 변수로 준다.

```sh
KACHI_AI_SCHEDULER_STORYSUMMARY_ENABLED=false ./scripts/app.sh ai-service start
```

테스트:

```sh
./gradlew :ai-service:test
```

Testcontainers 통합 테스트는 Docker 소켓을 찾지 못하면 실패한다.
Docker Desktop을 쓰면 소켓 경로를 함께 넘긴다.

```sh
DOCKER_HOST=unix://$HOME/.docker/run/docker.sock ./gradlew :ai-service:test
```

### 실호출 검증(realTest)

`src/test`는 실제 provider를 부르지 않는다. 실제로 부르는 테스트는 `src/realTest` 소스셋에 있고 `test`·`check`에 끼지 않는다.
모델을 더하거나 바꿀 때, 제공자 계정을 바꿀 때 돌려서 통과한 뒤 커밋한다.

```sh
./gradlew :ai-service:realTest                            # local 프로파일. Ollama 후보
./gradlew :ai-service:realTest -Pkachi.llm.profile=default   # 기본 yaml만. Groq·Mistral 후보
```

프로파일의 설정을 Spring 컨텍스트 없이 바인딩해 운영과 같은 조립(전송 client·`PromptingLlmModel`·가드)으로 후보를 만든다.
`default`는 기본 yaml만 쓰고, 그 밖의 이름은 `application-<profile>.yaml`이 있어야 한다.
secret은 기동 스크립트와 같은 순서로 찾는다. 환경변수 -> `.env.<profile>` -> `.env`이며 없으면 skip이 아니라 실패다.

검사하는 것은 셋이다.

- 모델마다 제공자의 `GET /models`에 wire id가 있는지. 토큰을 쓰지 않는다. Ollama는 `/api/tags`의 digest도 보고한다.
- 후보로 오른 (용도, 모델) 쌍마다 실제 생성 1회가 계약대로 돌아오는지. 요약과 확장의 JSON 계약이 달라 둘 다 본다.
- 요약 후보가 `max-input-tokens`를 채운 입력을 자르지 않고 읽는지. 길이가 같은 기사 한 건과 두 건의 입력 token 수로 전체를 어림해 견준다.

과금 여부로 클래스가 갈린다. `LlmVerificationTest`는 `billing: metered`를 뺀 후보, `LlmMeteredVerificationTest`는 `metered`만 돈다.
과금 후보가 없는 프로파일에서 후자는 0건이며 실패가 아니다.

결과는 stdout에 한 줄씩 나온다. 어느 주소를 검증했는지 보이도록 base-url을 싣는다.

```text
[realTest] profile=local listed model=OLLAMA_QWEN3_9B code=ollama/qwen3.5:9b billing=SELF_HOSTED baseUrl=http://localhost:11434/v1
[realTest] profile=local digest model=OLLAMA_QWEN3_9B code=ollama/qwen3.5:9b digest=6488c96fa5fa...
[realTest] profile=local generated model=OLLAMA_QWEN3_9B code=ollama/qwen3.5:9b use=STORY_SUMMARY served=qwen3.5:9b latency=12866ms tokens=430/95 developmentKind=DEVELOPMENT sentiment=POSITIVE title="..."
```

IntelliJ에서는 소스셋이 갈려 있어 `src/test` 전체를 어느 러너로 돌려도 realTest가 섞이지 않는다. realTest 클래스를 직접 실행하면 실호출이 나간다.

## 관련 문서

- [아키텍처](../docs/아키텍처.md)
- [도메인 모델](../docs/도메인모델.md)
- [테스트 전략](../docs/테스트전략.md)

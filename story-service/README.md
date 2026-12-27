# story-service

collector가 발행한 기사를 소비해 같은 사건 단위의 story로 조립하고, story 이벤트를 발행하는 서비스다.
기사 사실의 정본은 collector이고, 이 서비스는 기사의 소속(어느 story인가)과 story 상태의 정본이다.

## 구현 상태

- `Story`, `StoryArticle`, `StoryOutbox` 도메인 모델과 판정 기록(`LinkDecision`)
- `collector.news.collected` 소비와 newsId 멱등 재전달 흡수
- TEI 임베딩(`bge-m3`)·판정기(`bge-reranker-v2-m3`) adapter와 서킷
- Qdrant gRPC 후보 색인 adapter (72시간 창, payload index)
- 임계값 2단계 판정(자동 병합 / 판정기 / 새 story)과 골드셋 회귀(realTest)
- Mongo 트랜잭션(기사·story CAS·outbox) 후 색인 upsert
- 주기 작업: 닫기(48h), 어린 OPEN story 병합, 색인 정리
- 병합·닫힘과 색인 사이 실패 창의 조립 자가 수리
- 운영 API: 조회·병합·분리·색인 재구축, outbox 조회·복구
- outbox relay의 Kafka 발행 (`story.article.attached`, `story.merged`, `story.split`, `story.split-rejected`)
- `ai.story.split-requested` 소비와 분리 판정(자동 분리), 처리한 요청의 멱등 기록
- 자동 분리한 쌍의 병합 금지(`noMergeWith`)와 운영자 병합의 자동 분리 거부 표시(`autoSplitDisabled`)

## 조립 흐름

```text
Kafka collector.news.collected
  -> NewsCollectedKafkaListener
      -> AssembleStoryUseCase
          -> EmbeddingPort              -> TEI /embed (bge-m3)
          -> CandidateIndexPort.search  -> Qdrant gRPC (72h 창, top-10)
          -> StoryLinkJudge             -> TEI /rerank (회색 구간만)
          -> StoryAssemblyPersistencePort
              -> MongoDB story_articles + stories(version CAS) + story_outboxes (한 트랜잭션)
          -> CandidateIndexPort.upsert  -> Qdrant

StoryCloseScheduler · StoryMergeScheduler · IndexCleanupScheduler
  -> 각 Executor (실행 lock)
      -> 닫기 · 병합 · 색인 정리 유스케이스

StoryOutboxRelayScheduler
  -> StoryOutboxRelayExecutor
      -> RelayStoryOutboxUseCase
          -> StoryOutboxPublisherPort   -> Kafka story.article.attached / story.merged / story.split / story.split-rejected

Kafka ai.story.split-requested (split-request.enabled가 true일 때)
  -> SplitRequestedKafkaListener
      -> 분리 요청 유스케이스
          -> StoryReorganizePersistencePort
              -> MongoDB stories(version CAS) + story_articles + story_outboxes + story_split_requests (한 트랜잭션)
          -> CandidateIndexPort.upsert  -> Qdrant
```

판정은 후보 점수(그 story의 최근 기사 5건, 검색이 돌려준 기사와의 최대 코사인)가 θ_high(0.70) 이상이면 자동 병합,
θ_low(0.60) 미만이면 새 story, 사이면 판정기 점수 θ_judge(0.30)가 정한다. 모델이나 임계값을 바꾸면 골드셋으로 다시 잰다.

소비 실패 중 기사 결함(payload 불량, 모르는 schemaVersion, TEI INPUT 귀속)만 DLT(`story.assembly.dlt`)로 가고,
나머지는 같은 offset을 backoff로 다시 처리한다. TEI·Qdrant 장애 동안 소비는 멈추고 lag로 쌓이며 유실은 없다.

## 분리 요청 소비

ai-service는 요약 중 LLM이 다른 사건으로 판정한 기사들의 분리를 `ai.story.split-requested`로 요청한다.
이 서비스는 LLM 판정만으로 나누지 않고 임베딩으로 다시 확인한 뒤, 요청의 모든 기사에 `story.split`(나눔) 또는 `story.split-rejected`(거절)로 답한다.

- 요청 기사들과 남는 기사들의 기사 쌍 평균 코사인이 θ_high(0.70) 미만이면 나눈다.
- 나눈 두 story는 서로를 `noMergeWith`에 기록하고, 병합 job은 한쪽이라도 상대를 가진 쌍을 건너뛴다. 흡수한 story는 흡수된 story의 `noMergeWith`를 물려받고, 금지 상대가 다른 story에 흡수됐으면 `mergedInto`를 따라간 story를 금지 상대로 본다.
- 운영자 병합은 `noMergeWith`를 무시하고 그 쌍을 지운다. 살아남은 story에는 `autoSplitDisabled`가 남아 이후의 분리 요청을 거절한다.
- 같은 requestId의 요청은 한 번만 판정한다. 분리 또는 거절, 응답의 outbox 행, requestId 기록이 한 트랜잭션이다.
- 읽을 수 없는 요청만 DLT(`story.split-request.dlt`)로 가고, 나머지 실패는 같은 offset을 backoff로 다시 처리한다.
- 결과는 counter `kachi.story.split.auto{outcome,reason}`로 센다.

| 거절 사유 | 뜻 |
| --- | --- |
| `TOO_SIMILAR` | 요청 기사들과 남는 기사들의 기사 쌍 평균 코사인이 θ_high 이상이다 |
| `ALL_ARTICLES` | 요청이 story의 기사 전부다 |
| `AUTO_SPLIT_DISABLED` | 운영자가 병합한 story다 |
| `STORY_CLOSED` | story가 닫혔다 |
| `STORY_MERGED` | story가 다른 story에 흡수됐다 |
| `NOT_IN_STORY` | 그 기사가 요청의 story에 없다 |

소비자는 `kachi.story.consumer.split-request.enabled`로 켜고 기본값은 `false`다. 소비 그룹은 기사 소비자와 다른 `story-service-split-request`다.

## API

모두 관리자가 부르는 운영 API다. `Authorization: Bearer <access token>`에 관리자로 로그인해 받은 토큰을 넣는다. 응답은 `ApiResponse`(`success`·`data`·`error`)로 감싼다.

| 요청 | 응답 |
| --- | --- |
| 토큰이 없거나 유효하지 않음 | `401` |
| 관리자의 토큰이 아님 | `403` |
| 토큰을 확인할 공개 키를 user-service에서 받지 못함 | `500` |

`401`과 `403`에는 본문이 없다.

상태 확인(`/actuator/health`)과 지표(`/actuator/prometheus`)는 토큰 없이 부른다.

| 메서드·경로 | 동작 |
| --- | --- |
| `GET /api/v1/admin/stories?status=&from=&limit=` | story 목록. limit 기본 50 |
| `GET /api/v1/admin/stories/{storyId}` | story와 구성 기사·판정 기록 |
| `POST /api/v1/admin/stories/{storyId}/merge/{mergedStoryId}` | 운영자 병합. 앞이 뒤를 흡수한다 |
| `POST /api/v1/admin/stories/{storyId}/split` | body `newsIds[]`를 새 story로 분리. 전체 분리는 거부 |
| `POST /api/v1/admin/story-index/rebuild` | Mongo 임베딩으로 색인 재구축. started 또는 already-running. 실행 lock을 확인할 수 없으면 503 |
| `GET /api/v1/admin/story-outboxes?status=&limit=` | outbox 조회. status 기본 DEAD |
| `POST /api/v1/admin/story-outboxes/{outboxId}/recover` | DEAD 행을 PENDING으로. 발행은 relay가 한다 |

병합·분리는 OPEN story만 받는다. 닫힌 story의 벡터는 색인에 없다는 불변식 때문이다.

## 이벤트 발행

조립·병합·분리가 outbox 행을 같은 트랜잭션으로 기록하고, relay가 그 행을 Kafka로 내보낸다.
key는 storyId, value는 기록 시점의 계약 JSON이다. 계약 타입은 `story-contract` 모듈에 있다.

| eventType | topic | 계약 |
| --- | --- | --- |
| `ARTICLE_ATTACHED` | `story.article.attached` | `StoryArticleAttachedEvent` |
| `MERGED` | `story.merged` | `StoryMergedEvent` |
| `SPLIT` | `story.split` | `StorySplitEvent` |
| `SPLIT_REJECTED` | `story.split-rejected` | `StorySplitRejectedEvent` |

`story.article.attached`는 기사 내용과 붙은 뒤의 story 상태(keywords, articleCount)를 다 싣는다.
`story.article.attached`·`story.merged`·`story.split`은 그 story의 `Story.version`과 키워드·기사 수를 싣는다. topic 사이에는 순서 보장이 없어, 소비자는 version이 더 높은 값만 반영한다.
`story.split`은 운영자 분리와 자동 분리가 함께 쓰고, 원 story와 새 story 각각의 version·키워드·기사 수와 옮긴 newsId 목록을 싣는다.
`story.split-rejected`의 필드는 requestId, storyId, newsIds, reason, rejectedAt이다.
같은 story의 이벤트가 같은 파티션이라 순서가 지켜진다.
네 topic은 compaction 없이 delete 정책(`kachi.story.events.retention`, 기본 30일)이다. key가 storyId라 compaction이 걸리면 이전 attach 이벤트가 지워진다.
topic 선언은 `NewTopic` 빈으로 두고, 이미 있는 topic의 설정은 바꾸지 않는다.

스위치는 둘이고 뜻이 다르다.

| 키 | 뜻 | 기본값 |
| --- | --- | --- |
| `kachi.story.outbox.relay.enabled` | outbox를 읽어 발행 포트로 넘기는 relay | `true` |
| `kachi.story.events.enabled` | Kafka 발행 어댑터와 topic 선언 | `true` |

relay만 켜고 어댑터가 없으면 기동에 실패한다. test 프로파일은 둘 다 `false`다.

## Scheduler

주기 작업 셋과 relay가 각자 설정을 갖는다. 주기 작업 셋의 scheduler 빈은 항상 생기고 tick마다 `enabled`를 보고 꺼져 있으면 건너뛴다. relay scheduler는 `enabled`가 꺼져 있으면 빈을 만들지 않는다.

```yaml
kachi:
  story:
    jobs:
      close:
        interval: 10m
        close-after: 48h
      merge:
        interval: 10m
        scan-window: 24h
      cleanup:
        interval: 1h
    outbox:
      relay:
        fixed-delay: 5s
        batch-size: 50
        publishing-visibility-timeout: 60s
```

- 닫기: `lastArticleAt`이 `close-after` 지난 OPEN story를 닫고 색인에서 그 story의 벡터를 지운다.
- 병합: `openedAt`이 `scan-window` 안인 OPEN story끼리 기사 쌍 평균 코사인이 θ_high 이상이면 합친다. 생존자는 먼저 연 쪽이다.
- 정리: 후보 창(`assembly.candidate-window`)을 지난 기사 벡터를 지운다. 보관 창 키는 조립의 것을 같이 읽는다.
- relay: PENDING claim -> 발행 -> finalize CAS. visibility timeout이 지난 PUBLISHING 행을 회수한다.

lock 범위는 주기 작업과 색인 재구축이 `CLUSTER`, relay가 `INSTANCE`다. 구현은 in-memory라 단일 인스턴스 전제다.

## 저장소

자기 Mongo 데이터베이스 `kachi_story`다. 트랜잭션을 쓰므로 replica set 전제다.

| 컬렉션 | 인덱스 | 비고 |
| --- | --- | --- |
| `stories` | `{status, lastArticleAt}`, `{mergedInto}` | centroid는 double 배열 |
| `story_articles` | `{storyId, attachedAt desc}`, `{collectedAt}` | `_id`가 newsId다. 임베딩은 float32 Binary |
| `story_outboxes` | collector와 같음 | |
| `story_split_requests` | 처리 시각 TTL(30일) | `_id`가 requestId다. 처리한 분리 요청의 멱등 기록이고 보존 기간은 요청 topic의 retention 이상이다 |

Qdrant 컬렉션(`story-articles-bge-m3`)은 파생 캐시다. 점 id는 newsId, payload는 storyId·collectedAt·language이고
손상되면 `story-index/rebuild`로 Mongo의 임베딩에서 재구축한다. 임베딩 모델을 바꾸면 모델 code가 붙은 새 컬렉션을 만든다.

## 외부 연동

- **TEI 둘** (`infra/docker-compose.tei.yml`): 임베딩 `bge-m3`(8090), 판정기 `bge-reranker-v2-m3`(8091). HTTP `/embed`·`/rerank`만 부른다.
  기동 시 `/info`로 모델 일치를 검사해 부재·불일치는 기동 실패다. 기동 뒤 장애는 서킷이 소비를 멈춘다.
- **Qdrant** (`infra/docker-compose.qdrant.yml`): gRPC 6334. 공식 클라이언트 `io.qdrant:client`를 쓴다.
- **Kafka**: `collector.news.collected`·`ai.story.split-requested` 소비, `story.*` 발행. poll당 레코드 10건 제한은 CPU 추론 속도에 맞춘 값이다.
- **user-service**: 관리자 토큰의 공개 키를 `GET /.well-known/jwks.json`으로 받는다.

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          jwk-set-uri: ${kachi.story.jwk-set.user-service-base-url}/.well-known/jwks.json
          issuer-uri: kachi-user-service
          audiences: kachi-api
          authorities-claim-name: role
          authority-prefix: ROLE_

kachi:
  story:
    jwk-set:
      user-service-base-url: ${KACHI_USER_SERVICE_BASE_URL:}
      timeout: 3s
```

## 실행

```sh
./scripts/infra.sh story start     # Mongo, Kafka, TEI 둘, Qdrant
./scripts/app.sh story-service start
```

운영 API 호출(user-service가 떠 있어야 한다):

```sh
TOKEN="$(./scripts/admin-token.sh)"
curl -H @<(printf 'Authorization: Bearer %s' "$TOKEN") "http://localhost:8087/api/v1/admin/stories?status=OPEN"
```

실제 추론 서버를 부르는 테스트는 `src/realTest`에 있고 `test`·`check`에 끼지 않는다.

```sh
./scripts/infra.sh tei start && ./gradlew :story-service:realTest
```

TEI·Qdrant 주소는 `.env`의 `KACHI_STORY_TEI_EMBEDDING_BASE_URL`·`KACHI_STORY_TEI_RERANKER_BASE_URL`·`KACHI_STORY_QDRANT_HOST`·`KACHI_STORY_QDRANT_GRPC_PORT`로, user-service 주소는 `KACHI_USER_SERVICE_BASE_URL`로 바꾼다.
포트 배치는 `docs/포트-구성.md`, 통합 테스트 실행 조건은 `docs/테스트전략.md`를 따른다.

## 다음 작업

- ai-service가 `story.split`·`story.split-rejected`를 반영하면 분리 요청 소비자를 켠다.
- Schema Registry 도입은 정하지 않았다.

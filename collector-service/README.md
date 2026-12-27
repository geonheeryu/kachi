# collector-service

뉴스와 시장 데이터를 외부 provider에서 수집하고, 수집 실행 기록과 신규 뉴스를 MongoDB에 저장하는 서비스다.

구현 범위는 뉴스 수집이다. 시장 데이터 수집은 미구현이다.

## 구현 상태

- `News`, `CollectionRun`, `ProviderCollectionResult` 도메인 모델
- 정규화 URL hash 기반 중복 방어
- provider 발췌문·언어 보존
- 수집 키워드 기준 provider 호출
- 같은 수집 batch 안의 동일 URL 병합
- 저장 전 기존 URL hash 조회
- 저장 중 unique 충돌을 중복으로 집계
- provider별 수집 결과를 `CollectionRun`에 기록
- Google News RSS provider
- Naver Search API provider
- Finnhub Company News provider
- `user-service` 내부 API 기반 활성 키워드 조회
- scheduler 기반 자동 수집 진입점
- 운영 API 기반 수동 수집 진입점
- 단일 인스턴스 기준 중복 실행 방지
- MongoDB reactive persistence adapter
- 기사 저장과 한 트랜잭션인 outbox 기록, relay의 Kafka 발행

## 수집 흐름

```text
Scheduler 또는 운영 API
  -> NewsCollectionExecutor
      -> CollectNewsUseCase
          -> KeywordReaderPort
              -> user-service internal active keywords API
          -> NewsProviderPort
              -> Google News RSS
              -> Naver Search API
              -> Finnhub Company News
          -> NewsExcerptPort
              -> Naver Search API (Google이 처음 준 기사의 발췌문)
          -> ProviderKeywordCursorPersistencePort
              -> MongoDB provider_keyword_cursors
          -> NewsPersistencePort
              -> MongoDB news + collector_outbox (한 트랜잭션)
          -> CollectionRunPersistencePort
              -> MongoDB collection_runs

CollectorOutboxRelayScheduler
  -> CollectorOutboxRelayExecutor
      -> RelayCollectorOutboxUseCase
          -> CollectorOutboxPublisherPort
              -> Kafka collector.news.collected
```

`CollectNewsCommand.keywords`가 비어 있으면 `user-service`에서 활성 키워드를 조회한다.
수동 실행 요청에서 키워드를 직접 넘기면 해당 키워드만 수집한다.
발행된 지 `kachi.collector.news.max-age`(기본 `48h`)를 넘긴 기사는 저장하지 않는다. Google에서는 이 기간의 기사만 검색한다.
이 값은 story-service의 `kachi.story.jobs.close.close-after`보다 길게 두지 않는다.
Naver에는 수집 실행 한 번에 `max-requests-per-run`(31건)까지 요청한다. 발췌문을 찾는 요청이 먼저 쓰고 나머지로 키워드를 검색한다. 부르지 못한 키워드는 다음 실행이 먼저 부른다.

## API

모두 관리자가 부르는 운영 API다. `Authorization: Bearer <access token>`에 관리자로 로그인해 받은 토큰을 넣는다.

| 요청 | 응답 |
| --- | --- |
| 토큰이 없거나 유효하지 않음 | `401` |
| 관리자의 토큰이 아님 | `403` |
| 토큰을 확인할 공개 키를 user-service에서 받지 못함 | `500` |

토큰은 user-service의 공개 키로 확인한다. 공개 키는 처음 필요할 때 받아 두고, 받아 둔 키로 서명하지 않은 토큰이 오면 다시 받는다. 만료 시각에는 60초까지 오차를 허용한다.

상태 확인(`/actuator/health`)과 지표(`/actuator/prometheus`)는 토큰 없이 부른다.

뉴스 provider 연결 확인:

```http
GET /api/v1/admin/providers/news/{source}/health?keyword=NVIDIA
```

지원 source:

- `GOOGLE`
- `NAVER` (Naver API key 필요)
- `FINNHUB` (Finnhub API key 필요)

이 API는 외부 provider 호출과 응답 파싱까지만 확인한다.
뉴스 저장과 `CollectionRun` 기록은 하지 않는다.

응답 예시:

```json
{
  "success": true,
  "data": {
    "source": "GOOGLE",
    "keyword": "NVIDIA",
    "fetchedCount": 10,
    "samples": [
      {
        "title": "NVIDIA ...",
        "url": "https://news.google.com/...",
        "publishedAt": "2026-05-30T00:00:00Z"
      }
    ]
  },
  "error": null
}
```

지원하지 않는 source는 `400 BAD_REQUEST`, 꺼진 provider는 `404 NOT_FOUND`를 반환한다. provider 호출이 실패하면 `502 BAD_GATEWAY`와 `NEWS_PROVIDER_CALL_FAILED`를 반환한다. `error.message`에는 실패 코드(`NEWS_PROVIDER_TIMEOUT`, `NEWS_PROVIDER_CLIENT_ERROR` 등)와 호출 시점의 상세(status, 원인 예외의 메시지)가 실린다.

```json
{
  "success": false,
  "data": null,
  "error": {
    "code": "NEWS_PROVIDER_CALL_FAILED",
    "message": "NEWS_PROVIDER_CLIENT_ERROR news provider rejected the request: 401 Unauthorized from GET https://openapi.naver.com/v1/search/news.json"
  }
}
```

수동 뉴스 수집:

```http
POST /api/v1/admin/collections/news
```

요청 body는 생략할 수 있다. 생략하면 활성 키워드를 자동 조회한다.
키워드를 직접 넘기면 user-service를 조회하지 않고 그 키워드로 수집한다.

```json
{
  "keywords": ["NVIDIA", "AI 반도체"],
  "sources": ["GOOGLE"]
}
```

정상 응답:

```json
{
  "success": true,
  "data": {
    "id": "018f...",
    "targetType": "NEWS",
    "status": "SUCCEEDED",
    "startedAt": "2026-05-30T00:00:00Z",
    "finishedAt": "2026-05-30T00:00:03Z",
    "requestedKeywords": 2,
    "collectedCount": 10,
    "duplicateCount": 3,
    "failureCount": 0,
    "failureReason": null
  },
  "error": null
}
```

이미 수집이 실행 중이면 `409 CONFLICT`, 실행 lock을 확인할 수 없으면 `503 SERVICE_UNAVAILABLE`을 반환한다.

outbox 조회와 복구:

```http
GET /api/v1/admin/collector/outboxes?status=DEAD&limit=50
POST /api/v1/admin/collector/outboxes/{outboxId}/recover
```

조회 기본값은 `status=DEAD`, `limit=50`이고 `limit`은 1 이상 500 이하다. payload는 응답에 넣지 않는다.
복구는 DEAD 행을 PENDING으로 되돌리기만 하고 발행은 다음 relay tick이 한다. 없는 행은 `404`, DEAD가 아닌 행은 `409`다.

## 이벤트 발행

기사 한 건이 저장되면 같은 트랜잭션으로 outbox에 기록되고, relay가 그 행을 Kafka topic으로 내보낸다.
outbox 행 하나가 레코드 하나다. key는 기사 id, value는 기록 시점의 계약 JSON이다.
계약 타입은 `collector-contract` 모듈에 있다.

| eventType | topic | 계약 |
| --- | --- | --- |
| `NEWS_COLLECTED` | `collector.news.collected` | `CollectorNewsCollectedEvent` |

이벤트는 제목·발췌문·URL·출처·언어·시각·매칭 키워드를 다 싣는다. 소비자는 이 값만으로 처리하고 collector의 저장소를 읽지 않는다.
발췌문은 provider가 준 값이다. Google은 제목과 매체 이름만 주므로 Naver에서 제목이 같은 기사를 찾아 그 발췌문을 싣고, 없으면 Google이 준 값을 싣는다. 언어는 기사 언어다. Google은 설정 `language-code`의 값이고 Naver는 `ko`, Finnhub은 `en`으로 고정이다.
모든 필드가 항상 있다. 제목·발췌문·URL·발행 시각 중 하나라도 없는 provider item은 수집 시점에 제외된다.
topic은 기사 id compaction과 `kachi.collector.events.retention`(기본 30일) 삭제를 함께 건다. 기사는 저장 후 바뀌지 않으므로 그 기간 안에서는 처음부터 다시 읽어 재처리할 수 있다.
topic 선언은 `NewTopic` 빈으로 두고, 이미 있는 topic의 설정은 바꾸지 않는다.

스위치는 둘이고 뜻이 다르다.

| 키 | 뜻 | 기본값 |
| --- | --- | --- |
| `kachi.collector.outbox.relay.enabled` | outbox를 읽어 발행 포트로 넘기는 relay | `true` |
| `kachi.collector.events.enabled` | Kafka 발행 어댑터와 topic 선언 | `true` |

relay만 켜고 어댑터가 없으면 기동에 실패한다. local은 둘 다 켜고 test 프로파일은 둘 다 `false`다.
`PUBLISHING`인 채로 `kachi.collector.outbox.relay.publishing-visibility-timeout`(기본 60s)을 넘긴 행은 다음 relay 실행이 실패로 기록하고 재시도 대상으로 돌린다.

## Scheduler

뉴스 수집 scheduler 설정:

```yaml
kachi:
  collector:
    scheduler:
      news:
        enabled: true
        fixed-delay: 10m
        initial-delay: 30s
```

기본 설정은 `application.yaml`에 두고 test 프로필만 scheduler를 끈다. local은 운영과 같이 켜져 있다.
이미 수집이 실행 중이거나 실행 lock을 확인할 수 없으면 이번 tick은 건너뛰고 로그를 남긴다.

## 단일 인스턴스 실행 가정

중복 실행 방지는 `ExecutionLockPort` 뒤에 있다.
`CollectorExecutionLock`이 뉴스 수집을 `CLUSTER`, outbox relay를 `INSTANCE` 범위로 선언하고, executor는 이 포트로 실행 겹침 방지를 요청할 뿐 lock 구현을 모른다.

두 범위 모두 `InMemoryExecutionLockAdapter`로 이어져 있어 단일 collector 인스턴스 안에서만 유효하다.
인스턴스를 늘리면 `CLUSTER` 범위 작업이 인스턴스마다 따로 돌므로, 그 전에 `ExecutionLockConfig`의 범위-구현 연결을 distributed lock adapter로 바꾼다. executor와 진입점은 바뀌지 않는다.

## 외부 연동

### user-service

활성 키워드 조회:

```text
GET {KACHI_USER_SERVICE_BASE_URL}/api/v1/internal/keywords/active
X-Internal-Token: {KACHI_SERVICE_TOKEN_COLLECTOR}
```

`user-service`는 local 프로필로 기동할 때 키워드 `TRUMP`, `NVIDIA`, `SPACE-X`, `TESLA`, `이란`, `쿠바`, `호르무즈`, `브렌트유`, `국제유가`를 만든다.

설정:

```yaml
kachi:
  collector:
    clients:
      user-service:
        base-url: http://localhost:8080
        token: ${KACHI_SERVICE_TOKEN_COLLECTOR:}
        active-keywords-path: /api/v1/internal/keywords/active
        timeout: 3s
        max-in-memory-size: 262144
```

토큰의 공개 키 조회:

```text
GET {KACHI_USER_SERVICE_BASE_URL}/.well-known/jwks.json
```

설정:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          jwk-set-uri: ${kachi.collector.clients.user-service.base-url}/.well-known/jwks.json
          issuer-uri: kachi-user-service
          audiences: kachi-api
          authorities-claim-name: role
          authority-prefix: ROLE_

kachi:
  collector:
    jwk-set:
      timeout: 3s
```

### Google News RSS

Google News RSS는 API key 없이 수집할 수 있다. 공식 안정 JSON API가 아니므로 응답 구조나 접근 제한이 바뀔 수 있다.

상세 설정 근거는 [collector-service WebClient 설정](../docs/collector-webclient-설정.md)을 따른다.

### Naver News Search

Naver Search API의 뉴스 검색 endpoint를 provider로 사용할 수 있다.

```yaml
kachi:
  collector:
    providers:
      naver:
        enabled: true
        client-id: ${NAVER_CLIENT_ID}
        client-secret: ${NAVER_CLIENT_SECRET}
        display: 100
        sort: date
        excluded-press-codes: ["077", "091"]
```
기본으로 켜져 있고 credential이 없으면 기동에 실패한다. 쓰지 않을 환경은 `KACHI_COLLECTOR_PROVIDERS_NAVER_ENABLED=false`로 끈다.

`excluded-press-codes`에 있는 언론사 코드의 기사는 수집하지 않는다.

### Finnhub Company News

Finnhub Company News endpoint를 provider로 사용할 수 있다.
collector 키워드를 Finnhub의 company symbol로 보고 최근 N일 뉴스를 조회한다.

```yaml
kachi:
  collector:
    providers:
      finnhub:
        enabled: true
        api-key: ${FINNHUB_API_KEY}
        lookback-days: 7
```

기본으로 켜져 있고 credential이 없으면 기동에 실패한다. 쓰지 않을 환경은 `KACHI_COLLECTOR_PROVIDERS_FINNHUB_ENABLED=false`로 끈다.

## 저장소

`collector-service`는 MongoDB를 사용한다.

저장 대상:

- `news`: 수집된 뉴스. `urlHash`는 정규화 URL의 SHA-256이고 `(source, urlHash)`가 unique다
- `collection_runs`: 수집 실행 기록
- `provider_keyword_cursors`: provider마다 다음 수집 실행에서 처음 부를 키워드
- `collector_outbox`: 발행 대기 이벤트. `eventKey`(기사 id)가 unique다

MongoDB는 replica set이어야 한다. 기사와 outbox를 한 트랜잭션으로 쓴다.

로컬 MongoDB는 `infra/docker-compose.mongo.yml`로 실행한다.

```sh
docker compose -f infra/docker-compose.yml -f infra/docker-compose.mongo.yml up -d
```

## 실행

로컬 프로필 기본값:

```text
server.port=8082
spring.mongodb.uri=mongodb://localhost:27017/kachi_collector?replicaSet=rs0
spring.kafka.bootstrap-servers=localhost:9092
KACHI_USER_SERVICE_BASE_URL=http://localhost:8080
kachi.collector.scheduler.news.enabled=true
```

실행:

저장소 루트에서 실행한다.

```sh
./scripts/app.sh collector-service start
```

운영 API를 부를 관리자 토큰 받기(user-service가 떠 있어야 한다):

```sh
TOKEN="$(./scripts/admin-token.sh)"
```

Google RSS 연결 확인:

```sh
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8082/api/v1/admin/providers/news/GOOGLE/health?keyword=NVIDIA"
```

Naver News Search 연결 확인:

```sh
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8082/api/v1/admin/providers/news/NAVER/health?keyword=NVIDIA"
```

Finnhub Company News 연결 확인:

```sh
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8082/api/v1/admin/providers/news/FINNHUB/health?keyword=NVDA"
```

collector 단독 뉴스 수집 smoke:

```sh
curl -X POST "http://localhost:8082/api/v1/admin/collections/news" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"keywords":["NVIDIA"],"sources":["GOOGLE"]}'
```

테스트:

```sh
./gradlew :collector-service:test
```

## 다음 작업

- `CollectionRun` 조회 API 추가
- Google RSS 리다이렉트 URL을 원문 URL로 해석
- Google RSS 제목/언론사명 정규화
- 분산 실행이 필요해지는 시점에 distributed lock 도입

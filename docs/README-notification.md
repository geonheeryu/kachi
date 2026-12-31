# Notification
> 요약 이벤트를 구독자에게 **유실 없이, 한 번만** 전달하는 알림 발송 파이프라인

kachi의 notification 컨텍스트를 한곳에서 읽는 문서다. 핵심만 적고, 결정의 배경과 상세 규칙은 링크한 문서가 정본이다.

---

## 1. 개요

### 목표

| 유실 없음 | 사용자에게 한 번만 | 사람 없이 회수 |
| --- | --- | --- |
| 접수된 알림은 저장과 발행 사이 어느 지점에서 죽어도 다시 발행된다 | Kafka 재전달, 리밸런스, worker 장애가 있어도 같은 알림이 두 번 가지 않는다 | 처리 중 멈춘 건은 자동으로 회수하고, 자동으로 못 푸는 건만 운영 API로 넘긴다 |

### 시스템 아키텍처

![notification 아키텍처](images/notification-architecture.svg)

①~④는 [멱등 가드](#네-층-멱등-가드)의 층 번호다. 발송 채널 중 Slack·Discord·Telegram은 실제 sender, SMS·카카오·이메일은 mock sender다.

### Kafka 토픽

| 토픽 | 발행 | 파티션 키 | 소비 그룹 | 실패하면 |
| --- | --- | --- | --- | --- |
| `ai.summary.created`, `ai.story.quarantined`, `ai.story.articles-excluded` | ai-service | `storyId` | `notification-routing` | 1초에서 2배씩 30초까지 늘린 간격으로 끝날 때까지 재시도. 읽을 수 없거나 모르는 `schemaVersion`이면 바로 `notification.routing.dlt` |
| `notification.requested` | routing | `requestId` | `notification-service` | 1초 간격 3회 뒤 `notification.requested.dlt`. 같은 요청의 앞선 접수가 끝나지 않았으면 5초 간격 25회 뒤 |
| `notification.dispatch` | service relay | `recipientId` | `notification-worker` | 수동 ack. 1초 간격 3회 뒤 `notification.dispatch.dlt` |
| `notification.dispatch.dlt` | worker | 원본 키 | `notification-worker-dlt` | MongoDB 저장이 성공한 뒤에만 ack |

`notification.dispatch`는 수신자가 파티션 키라 한 수신자의 메시지는 발행된 순서대로 소비된다. 발행에 실패해 다시 시도한 알림은 뒤에 접수한 알림보다 늦게 발행될 수 있고, 수신자가 다른 알림 사이의 순서는 보장하지 않는다.

여러 건 재발송은 수신자와 채널이 같은 알림의 발행을 2초씩 띄운다. 그래서 미뤄 둔 재발송은 같은 수신자에게 나중에 접수한 알림보다 늦게 나갈 수 있다.

---

## 2. 기술 스택

- Kotlin, Java 21, Spring Boot 4 (WebFlux, Coroutines)
- MongoDB replica set: 알림·outbox·이력·DLT 저장과 트랜잭션
- MySQL, jOOQ, Flyway: 라우팅 작업 저장
- Redis: 멱등 마커, 수신 주소 캐시
- Kafka: 단계 사이의 전달과 재전달, DLT
- Micrometer, Prometheus, Grafana
- Testcontainers, ArchUnit, UUID v7

---

## 3. 모듈 구조

| 모듈 | 포트 | 책임 |
| --- | --- | --- |
| `notification-contract` | - | Kafka 이벤트 계약 |
| `notification-core` | - | 도메인, inbound·outbound 포트, 유스케이스. Spring에 의존하지 않는다 |
| `notification-routing` | 8086 | story 요약 이벤트를 구독 수신자 x 채널 알림 요청으로 fan-out |
| `notification-service` | 8084 | 접수, outbox relay, 받은 알림 조회, 운영 API |
| `notification-worker` | 8085 | dispatch 소비, 채널 발송, 회수, DLT 저장 |

![notification 모듈 의존](images/notification-modules.svg)

service와 worker는 core와 contract에, routing은 contract에 의존하고, core는 다른 모듈에 의존하지 않는다. service와 worker는 adapter와 조립만 갖고, 유스케이스는 저장·발행·선점·발송을 포트로만 본다. 의존 방향과 배치 규칙은 모듈별 ArchUnit 테스트가 검사한다.

상세문서: [아키텍처](아키텍처.md)

---

## 4. 핵심 설계 요약

### Transactional Outbox

DB 저장과 Kafka 발행은 한 트랜잭션으로 묶이지 않는다. 알림(`REQUESTED`)과 outbox(`PENDING`)를 한 MongoDB 트랜잭션에 기록하고, relay가 행마다 claim해 발행한 뒤 broker ack를 받고 claim이 그대로일 때만 결과를 확정한다. relay는 결과를 outbox에만 확정하고 알림은 건드리지 않으며, worker는 `REQUESTED`에서 claim한다. 실패는 지수 backoff(1초~1분)로 3회까지 시도하고, 그 뒤는 `DEAD`로 두어 운영 API로 복구한다. 회수가 만들 수 있는 중복 발행은 worker 쪽 멱등 가드가 흡수한다.

### 네 층 멱등 가드

층마다 막는 상황이 다르고 서로를 대신하지 않는다.

| # | 층 | 장치 | 막는 상황 | 못 막는 상황 |
| --- | --- | --- | --- | --- |
| ① | 접수 | Redis SET NX(24시간) + `requestId` unique index | 같은 요청으로 알림이 두 개 생기는 것 | 하나뿐인 알림의 재발송 |
| ② | 소비 | Redis SET NX(5분) + `PROCESSING` claim | 재전달, 리밸런스로 두 worker가 동시에 실행 | 회수 뒤의 재발송 |
| ③ | vendor 키 | 알림마다 고정된 멱등 키(24시간)를 sender에 전달 | 재시도로 같은 요청이 vendor에 두 번 가는 것 | 키를 받지 않는 webhook 채널 |
| ④ | 발송 직전 | `notification:sent:{requestId}` SET NX(24시간) | vendor 호출 뒤 저장 전에 죽어, 회수 후 다시 나가는 것 | 호출 직전에 죽은 한 건은 다시 보내지 않는다 |

조정의 기준은 Redis 마커가 아니라 DB claim이다. 마커는 불필요한 DB 접근을 줄이는 1차 필터다.

④는 중복보다 누락을 택한 결정이다. 같은 알림을 두 번 받는 것은 사용자가 바로 알아채지만, 빠진 한 건은 다음 요약에서 이어진다.

상세문서: [알림 멱등 가드](알림-멱등-가드.md)

### 상태 전이와 처리권

**Notification** (8 states)

![Notification 상태 전이](images/notification-states.svg)

파란 선은 조건부 update(CAS)로 지키는 전이다. 종착 상태는 `SENT`, `SUPPRESSED`, `DEAD`, `OUTCOME_UNKNOWN`이다. `OUTCOME_UNKNOWN`은 채널에 나갔는지 모르는 채 끝난 알림이고 자동으로 다시 보내지 않는다. 운영자의 재발송은 이 상태를 바꾸지 않고 새 알림을 접수한다. `FAILED`는 이력만 남기고 같은 저장에서 `RETRY_WAIT`나 `DEAD`로 넘어간다.

**Outbox** (4 states)

![Outbox 상태 전이](images/notification-outbox-states.svg)

처리권을 얻는 전이와 결과를 확정하는 전이는 모두 조건부 update로 한쪽만 통과시킨다.

| 전이 | update가 성립하는 조건 | 어긋나면 |
| --- | --- | --- |
| outbox claim | `_id` + `PENDING` + `nextRetryAt ≤ now` | 다른 relay가 가져간 것. 건너뛴다 |
| outbox 결과 확정 | `_id` + `PUBLISHING` + `claimedAt` + `claimedBy` | 회수된 뒤 도착한 늦은 결과. 버린다 |
| 알림 claim | `_id` + status ∈ {`REQUESTED`, `RETRY_WAIT`} | 현재 상태를 다시 읽어 재시도 또는 skip |
| 알림 결과 확정 | `_id` + `PROCESSING` + `claimedAt` + `claimedBy` | 늦은 worker의 결과. 현재 DB 상태를 따른다 |

aggregate는 불변이고 전이 메서드가 새 인스턴스를 돌려준다. 전이 전 인스턴스가 들고 있는 claim 값이 확정의 기대값이다. 회수가 행을 가져가면 두 값이 바뀌므로, 별도 version 필드 없이 claim이 fencing token 역할을 한다. `PUBLISHING`과 `PROCESSING`에 30초 넘게 머문 행은 scheduler가 회수한다.

상세문서: [도메인 모델](도메인모델-notification.md)

### 실패 분류와 재시도

sender는 호출 결과를 다음 가운데 하나로 나누고, 실패는 `RetryFailure(source, category)`로 돌려준다.

| 결과 | 조건 | 처리 |
| --- | --- | --- |
| 성공 | 2xx | `SENT` |
| rate limit | 429 | 재시도 |
| 일시 실패 | 504와 524를 뺀 5xx, 요청을 쓰기 전의 실패(DNS 조회, 연결, TLS handshake) | 재시도 |
| 영구 실패 | 429를 뺀 4xx, http 주소가 아닌 webhook 주소, 빈 본문 | `DEAD` |
| 결과 불명 | 504와 524, 요청을 쓰기 시작한 뒤의 실패(응답 timeout, connection reset), 성공했는지 확인하지 못한 2xx | `OUTCOME_UNKNOWN` |

재시도할지는 core의 `RetryPolicy`가 정하고, listener는 분류 결과만 보고 ack 여부를 정한다. 그래서 알림 상태와 Kafka 재시도 시점이 어긋나지 않는다. 결과 불명은 채널이 이미 받았을 수 있어 `RetryPolicy`를 거치지 않고 끝낸다.

한도를 다 쓴 알림은 `DEAD`로 저장하고 ack한다. DLT는 깨진 payload나 채널을 부르기 전의 예상 밖 예외처럼 처리 자체가 불가능한 메시지를 받는 곳이다. DLT 메시지는 원본 위치(topic·partition·offset)를 unique 키로 저장한다.

### fan-out과 결정적 requestId

routing은 계약 모듈에만 의존하는 독립 프로세스다. fan-out이 접수 API와 자원을 나눠 쓰지 않게 하려는 분리다.

요청 키는 입력만으로 정해진다.

- 요약 알림은 `sum:{storyId}:{version}:u:{recipientId}:c:{CHANNEL}`, story 격리 알림은 `qrt:{quarantineId}:u:{recipientId}:c:{CHANNEL}`, 기사 제외 알림은 `exc:{storyId}:{cutSeq}:u:{recipientId}:c:{CHANNEL}`이다.
- 키에 키워드가 없으므로 한 사용자가 story의 키워드를 몇 개 구독했든 story 한 버전에 채널당 한 통이다.

요약 알림의 수신자는 user-service의 구독 수신자 조회를 페이지 단위로 읽어 정한다. 격리 알림과 기사 제외 알림의 수신자는 user-service에서 조회한 관리자다.

- story의 키워드가 100개를 넘으면 100개씩 나눠 조회한다. 양쪽에 걸린 수신자도 한 통을 받고, 본문 머리에는 먼저 조회한 쪽의 키워드만 나온다.
- 페이지의 요청을 동시에 발행하고 broker ack를 모두 받으면 `RoutingJob`에 다음 커서를 저장한다.
- routing이 중간에 죽으면 재전달 때 저장된 커서부터 잇는다. 커서 뒤 페이지의 이미 발행된 요청은 같은 `requestId`라 접수 쪽 멱등이 거른다.
- 요약 본문의 머리에는 그 수신자가 구독한 키워드의 `displayName`이 들어간다.
- routing은 원천이 Kafka 레코드라 outbox를 두지 않는다.
- 실패한 이벤트를 재시도하는 동안 같은 topic의 뒤 이벤트는 기다린다.

키워드가 없는 요약 이벤트는 재시도 없이 `notification.routing.dlt`로 간다.

### 발송 직전 주소 조회와 스킵

수신 주소는 이벤트에 싣지 않는다. worker가 claim한 뒤 `(recipientId, channel)`로 user-service에서 조회하고, 결과는 "없음"까지 포함해 Redis에 5분 캐시한다. 발송 경로의 입력은 수신자, 채널, 주소, 내용 넷뿐이다.

주소가 없으면 발송 시도 없이 `SUPPRESSED`로 끝내고 시도 횟수를 올리지 않는다. 조회 자체가 실패하면 발송 실패와 같은 재시도 분류를 탄다. 404 응답은 오류 코드가 `CHANNEL_BINDING_NOT_FOUND`일 때만 주소가 없는 것으로 처리하고, 그 밖의 404는 조회 실패로 처리한다.

채널 바인딩의 변경은 최대 5분 뒤에 발송에 반영된다.

### 채널은 sender 포트 하나로

core에는 `NotificationSender` 포트(`supports(channel)`, `send`)만 둔다. vendor마다 sender, 전용 HTTP client, 요청·응답 DTO를 따로 두고, 응답을 공통 실패 분류로 바꾸는 일까지가 adapter의 책임이다. 채널을 추가할 때 고치는 곳은 새 sender adapter와 설정뿐이다.

실제 sender는 `kachi.notification.sender.<vendor>.enabled`가 `true`일 때 등록된다. mock sender는 실제 sender가 켜진 채널을 빼고 나머지 설정된 채널만 맡는다.

### 지표와 장애 알람

서비스가 멈추거나 알림이 발송되지 못하고 남으면 Grafana가 Slack으로 알린다. 지표와 장애 알람의 목록은 [모니터링](모니터링.md)에 있다.

---

## 5. 테스트 전략

그 층에서만 드러나는 것을 그 층에서 검증한다.

| 층 | 환경 | 검증하는 것 |
| --- | --- | --- |
| 도메인·유스케이스 | fake 포트, 고정 Clock | 상태 전이 가드, 재시도 판정, claim 경합과 늦은 결과의 분기 |
| adapter 통합 | Testcontainers MongoDB replica set, MySQL, Redis | 조건부 update의 원자성, 트랜잭션 롤백, unique index, TTL |
| 경계 계약 | Testcontainers Kafka | 실제 broker에서 소비해 발행하기까지의 계약, 모르는 스키마 버전의 DLT |
| e2e | bootJar 컨테이너 8개 | 기사 수집부터 발송 완료까지, 프로세스 사이의 타이밍 |

인프라가 없으면 건너뛰지 않고 실패한다. 통합 테스트도 운영과 같은 unique index를 만든다.

상세문서: [테스트 전략](테스트전략.md)

---

## 6. API 요약

notification-service만 HTTP API를 갖는다. 경로 앞에 `/api/v1`이 붙는다.

| 경로 | 요청에 넣는 값 | 없거나 유효하지 않음 |
| --- | --- | --- |
| `POST /notifications` | `X-Internal-Token: <서비스 토큰>` | `401 SERVICE_TOKEN_REQUIRED` |
| `/me/**` | 사용자의 `Authorization: Bearer <access token>` | `401 ACCESS_TOKEN_REQUIRED` |
| `/admin/**` | 관리자의 `Authorization: Bearer <access token>` | `401 ACCESS_TOKEN_REQUIRED` |

역할이 다른 access token이면 본문 없이 `403`이다. 접수 API의 서비스 토큰은 `KACHI_SERVICE_TOKEN_HASH_NOTIFICATION_REQUEST`에 해시를 넣은 것이고, 비우면 접수 API의 요청을 모두 거부한다. 토큰을 확인하는 방법은 [인증-인가.md](인증-인가.md)에 있다.

| Method | Path | 설명 |
| --- | --- | --- |
| POST | `/notifications` | 알림 요청 접수. `requestId`로 멱등, `202`. 같은 요청을 저장하는 중이면 `409` |
| GET | `/me/notifications` | 로그인한 사용자가 받은 알림. 최근에 접수한 순이고 `size`(기본 20, 100까지)와 `cursor`(앞 응답의 `nextCursor`)로 나눠 읽는다 |
| GET | `/admin/notifications` | 관리자의 알림 검색. 조건은 표 아래에 있다 |
| GET | `/admin/notifications/{notificationId}/histories` | 알림 한 건의 상태 전이 이력 |
| POST | `/admin/notifications/{notificationId}/resend` | 원래 알림의 상태에 관계없이 같은 내용의 새 알림을 접수, `202`. 화면에서 본 횟수(`seenResendCount`)와 사유(`reason`, 500자까지)가 필수이고, 횟수가 저장된 값과 다르면 `409`와 저장된 횟수 |
| POST | `/admin/notifications/resend` | 고른 알림을 100건까지 한 사유로 다시 접수. 알림마다의 결과를 `200`으로 돌려준다 |
| GET | `/admin/notification-outboxes` | 상태와 만든 시각으로 찾는 outbox 목록. 조건은 아래에 있다 |
| POST | `/admin/notification-outboxes/{outboxId}/recover` | DEAD outbox와 그 알림을 다시 발행하도록 복구. 사유(`reason`, 500자까지)가 필수이고, 알림이 발송 중이거나 끝났으면 `409` |
| GET | `/admin/notification-dlt-messages` | 상태와 DLT에 들어간 시각으로 찾는 DLT 메시지 목록. 조건은 아래에 있다 |
| GET | `/admin/notification-dlt-messages/{messageId}` | DLT 메시지 상세 |
| POST | `/admin/notification-dlt-messages/{messageId}/discard` | DLT 메시지 폐기. 사유(`reason`, 500자까지)가 필수이고, 이미 처리한 메시지면 `409` |
| GET | `/admin/notification-operations` | 재발송, outbox 복구, DLT 폐기의 기록. 최근 순이고, 기간(`from` 포함, `until` 제외)은 필수, 종류(`type`)는 선택이며 `size`(기본 20, 100까지)와 `cursor`(앞 응답의 `nextCursor`)로 나눠 읽는다 |

`GET /admin/notifications`는 최근에 접수한 순으로 나눠 돌려준다. 빠진 조건은 거르지 않고, 값이 빈 조건은 `400`이다.

| 이름 | 뜻 | 빠졌을 때 |
| --- | --- | --- |
| `from`, `until` | 접수 시각의 기간(`from` 포함, `until` 제외) | `400` |
| `status` | 상태. 여러 번 적을 수 있다 | 모든 상태 |
| `channel` | 발송 채널 하나 | 모든 채널 |
| `recipientId` | 수신자 하나 | 모든 수신자 |
| `failureReason` | 실패 사유에 든 글자, 200자까지. 대소문자를 구분한다 | 사유로 거르지 않음 |
| `excludeResent` | 이미 다시 보낸 알림을 뺄지 | `false` |
| `cursor` | 앞 응답의 `nextCursor` | 첫 페이지 |
| `size` | 한 번에 읽는 건수, 100까지 | `20` |

`requestId`를 적으면 그 요청의 알림 한 건을 찾는다. 다른 값과 함께 적으면 `400`이고, 없으면 빈 목록이다.

`GET /admin/notification-outboxes`는 outbox를 만든 시각, `GET /admin/notification-dlt-messages`는 메시지가 DLT에 들어간 시각의 최근 순으로 나눠 돌려준다. 값이 빈 조건은 `400`이다.

| 이름 | 뜻 | 빠졌을 때 |
| --- | --- | --- |
| `from`, `until` | 순서를 정하는 시각의 기간(`from` 포함, `until` 제외) | `400` |
| `status` | 상태. 여러 번 적을 수 있다 | 모든 상태 |
| `cursor` | 앞 응답의 `nextCursor` | 첫 페이지 |
| `size` | 한 번에 읽는 건수, 100까지 | `20` |

알림 한 건의 재발송이 `500`으로 끝나면 접수됐을 수도 있다. 같은 본문으로 다시 요청하면 되고, 이미 접수됐으면 `409`가 온다.

여러 건 재발송(`POST /admin/notifications/resend`)의 본문은 `targets`(알림마다 `notificationId`와 화면에서 본 횟수 `seenResendCount`)와 `reason`(500자까지)이다. 응답의 `results`는 고른 순서대로 알림마다 하나이고, `originalId`와 `outcome`을 담는다.

| `outcome` | 뜻 | 함께 오는 값 |
| --- | --- | --- |
| `ACCEPTED` | 새 알림으로 접수함 | `notificationId`, `resendCount` |
| `NOT_FOUND` | 고른 알림이 없음 | 없음 |
| `COUNT_MISMATCH` | 다른 재발송이 먼저 접수됨 | `resendCount`(저장된 횟수) |
| `UNKNOWN` | 접수됐는지 알 수 없음 | 없음 |
| `NOT_ATTEMPTED` | 앞 알림이 `UNKNOWN`이라 시도하지 않음 | 없음 |

`UNKNOWN`과 `NOT_ATTEMPTED`인 알림은 본 횟수를 그대로 두고 다시 요청한다. 응답을 받지 못했으면 같은 본문으로 다시 요청한다. 이미 접수된 알림은 `COUNT_MISMATCH`로 오고 나머지는 접수된다.

---

## 7. 남은 한계와 운영 확장 설계

이 구조가 보장하지 않는 것과 개선 방향이다. 전부 미구현이고, 구현할 때 ADR로 확정한다.

| 우선 | 항목 | 상태 | 개선 방향 |
| --- | --- | --- | --- |
| P1 | 회수 전 재전달 시 `RETRY_WAIT` 잔류 가능성 | worker가 claim 뒤 죽고 회수 전에 같은 메시지가 재전달되면 소비 선점이 남아 중복으로 ack된다 | 재현 테스트를 먼저 쓰고, `RETRY_WAIT`를 다시 투입하는 경로를 둔다 |
| P2 | 발송 재시도 간격 | 고정 1초 간격 3회, 같은 토픽에서 제자리 재시도 | 재시도 전용 토픽 분리, `Retry-After`와 jitter 반영 |
| P2 | 복구 순간의 트래픽 제어 | vendor별 호출 차단, 동시 호출 제한, 재시도 총량 제한이 없다 | vendor별 서킷 브레이커와 동시 호출 제한부터 적용한다 |
| P2 | 조회 캐싱 | 모든 조회가 매번 MongoDB를 읽는다 | 아래 |
| P2 | DB 읽기·쓰기 분리 | 모든 읽기와 쓰기가 primary 하나로 간다 | 아래 |
| P2 | 성능 수치 없음 | 부하 테스트와 SLO가 없다 | fan-out 지연, relay 처리량, 접수~발송 지연의 기준선을 측정한다 |

### DB 읽기·쓰기 분리

MongoDB replica set에서는 Master / Secondary DataSource 분리가 read preference 선택이 된다. 로컬에서는 같은 DB를 보더라도 운영 프로파일에서는 설정만으로 나뉘게 한다.

| 작업 | 읽는 노드 | 이유 |
| --- | --- | --- |
| 접수, claim, 결과 확정, 트랜잭션, DLT 저장 | primary | CAS와 트랜잭션의 정합성 |
| 수신자 본인의 최근 알림 조회 | primary | 방금 받은 알림이 보여야 한다 |
| 운영 목록·이력 조회 | secondary | 실시간성 요구가 낮다 |

조회 포트의 adapter만 조회용 `ReactiveMongoTemplate`을 쓰게 하고, 그 read preference를 설정값 하나로 정한다. URI에 `readPreference`를 붙이면 CAS 읽기까지 secondary로 가므로 쓰지 않는다. 조회는 notification-service에 두되, 트래픽이 발송 경로에 영향을 줄 만큼 커지면 별도 모듈로 분리한다.

```yaml
kachi:
  notification:
    query:
      read-preference: primary              # local
      # read-preference: secondary-preferred  # staging, production
```

### 조회 캐싱

가장 자주 보는 첫 구간만 짧은 TTL로 캐싱한다. 상태가 계속 바뀌는 데이터이므로 "얼마나 늦게 보여도 되는가"를 조회 용도별로 정한다.

| 조회 | 캐시 | 허용 지연 | 이유 |
| --- | --- | --- | --- |
| 목록의 첫 구간 (최근 100건) | 적용 | 60초 | 조회 대부분이 첫 구간이다 |
| 그 뒤 구간 | 미적용 | - | 적중률이 낮고 키 수만 는다 |
| 알림 한 건의 상태 전이 이력, DLT 상세 | 미적용 | - | 단건 조회이고, 복구 판단에 최신 값이 필요하다 |

조회 포트 앞에 Redis decorator를 두고, 무효화는 TTL만 쓴다. 복구 조작은 조건부 update라 낡은 목록을 보고 실행해도 중복되지 않는다.

---

## 8. 실행

```sh
./scripts/infra.sh notification start        # MySQL, MongoDB, Redis, Kafka
./scripts/app.sh notification-routing start
./scripts/app.sh notification-service start
./scripts/app.sh notification-worker start
```

```sh
./gradlew :notification-core:test :notification-routing:test :notification-service:test :notification-worker:test
./gradlew :e2e-test:e2eTest                  # 구독 등록부터 발송 완료까지
```

env 파일과 프로파일은 [루트 README](../README.md), 실제 채널로 확인하는 절차는 [전체 사이클 스모크](전체-사이클-스모크.md)에 있다.

---

## 9. 문서

| 문서 | 내용 |
| --- | --- |
| [도메인 모델](도메인모델-notification.md) | 알림·outbox·이력·DLT의 속성, 행위, 상태 전이 규칙 |
| [알림 멱등 가드](알림-멱등-가드.md) | 네 층의 가드와 각 층이 막는 상황 |
| [테스트 전략](테스트전략.md) | 계약 통합 테스트와 e2e 모듈 |

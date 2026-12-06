# 019. notification 운영 모니터링 및 관측성 설계

## 결정

notification의 1차 관측성은 Prometheus scrape, Micrometer business metric, Grafana dashboard, Grafana alerting으로 구성한다.

```text
notification-service ─┐
                      ├─ /actuator/prometheus ─> Prometheus ─> Grafana
notification-worker ──┘
```

- Spring Boot Actuator의 `/actuator/prometheus`를 Prometheus가 scrape한다.
- business metric은 runtime adapter가 Micrometer로 기록한다.
- `notification-core`는 Spring/Micrometer에 의존하지 않는다. core use case 결과를 service/worker adapter가 metric으로 변환한다.
- Grafana는 Prometheus를 datasource로 사용하며, notification 흐름의 처리량과 실패 결과를 표시한다.
- Grafana alerting이 같은 datasource를 평가해 경보를 Slack으로 보낸다.
- trace와 구조화 log 수집은 이 구성에 포함하지 않는다.

## 관측 대상

알림이 요청부터 최종 발송 또는 운영 보관까지 어느 단계에 있는지 확인한다.

```text
request
  -> outbox publish
  -> dispatch
  -> sender
  -> DLT persist
```

| 단계 | 확인할 질문 | metric |
| --- | --- | --- |
| request | 요청이 접수됐는가, 중복·잘못된 요청·실패가 있었는가 | `kachi_notification_request_total` |
| outbox publish | DB에 저장된 dispatch가 Kafka로 발행됐는가 | `kachi_notification_outbox_publish_total` |
| dispatch | worker가 발송을 `SENT`, `RETRY_WAIT`, `DEAD`, `SUPPRESSED` 중 어디로 처리했는가 | `kachi_notification_dispatch_total` |
| recipient resolve | 발송 직전 주소 조회가 캐시와 user-service 중 어디서, 어떤 결과로 끝났는가 | `kachi_notification_recipient_resolve_total` |
| sender | 채널 sender가 성공·일시 실패·영구 실패·rate limit 중 무엇을 반환했는가 | `kachi_notification_sender_total` |
| DLT persist | 재시도 종료 메시지가 운영 저장소에 보관됐는가 | `kachi_notification_dlt_persist_total` |
| stale processing recovery | 처리 중 멈춘 notification을 회수했는가 | `kachi_notification_processing_recovery_total` |

처리 시간은 request, outbox publish, dispatch, sender, stale processing recovery에 Timer로 기록한다. 1차 Grafana dashboard는 흐름별 처리량과 결과를 우선 표시하고, latency panel은 실제 SLO가 정해질 때 추가한다.

## metric 기록 방식

각 runtime adapter는 core 결과를 고정된 metric 이름과 tag 값으로 변환한다.

| 실행 위치 | recorder | 기록 시점 |
| --- | --- | --- |
| notification-service HTTP/Kafka inbound adapter | `NotificationServiceMetrics` | request accepted, duplicated, invalid, failed |
| outbox publish scheduler | `NotificationServiceMetrics` | publish 단건 결과와 scheduler tick 시간 |
| notification-worker Kafka listener | `NotificationWorkerMetrics` | dispatch 결과와 listener 처리 시간 |
| sender adapter | `NotificationWorkerMetrics` | channel sender 결과와 호출 시간 |
| DLT listener | `NotificationWorkerMetrics` | MongoDB DLT 저장 성공 또는 실패 |
| stale processing recovery scheduler | `NotificationWorkerMetrics` | 회수 결과와 scheduler tick 시간 |

metric 이름과 tag는 runtime module의 metric contract에 정의한다. adapter는 임의 문자열 대신 recorder method를 호출한다.

## metric 계약

Prometheus에서는 Micrometer 이름의 점(`.`)이 underscore(`_`)로 변환되고 Counter에는 `_total`, Timer에는 `_seconds` suffix가 붙는다.

| metric | type | tag | 값 |
| --- | --- | --- | --- |
| `kachi_notification_request_total` | Counter | `source`, `channel`, `result` | source: `http`, `kafka`; result: `accepted`, `duplicated`, `invalid`, `failed` |
| `kachi_notification_outbox_publish_total` | Counter | `result` | `published`, `failed` |
| `kachi_notification_dispatch_total` | Counter | `channel`, `status`, `classification`, `result` | result: `sent`, `retry_wait`, `dead`, `suppressed`, `duplicated`, `unexpected_status`, `invalid_payload`, `not_ready`, `failed` |
| `kachi_notification_recipient_resolve_total` | Counter | `channel`, `result`, `source` | result: `available`, `unavailable`, `failed`; source: `cache`, `user_service` (ADR 028) |
| `kachi_notification_sender_total` | Counter | `channel`, `result`, `failure_category` | result: `success`, `rate_limited`, `transient_failure`, `permanent_failure`, `unexpected` |
| `kachi_notification_dlt_persist_total` | Counter | `result` | `persisted`, `persist_failed` |
| `kachi_notification_processing_recovery_total` | Counter | `result` | `retry_wait`, `dead`, `skipped` |

`notificationId`, `requestId`, `recipient`, error message, 외부 API 세부 error code는 metric tag로 사용하지 않는다. 이 값들은 series 수를 무제한으로 늘리므로, 단건 분석이 필요하면 log 또는 이후 trace에서 사용한다.

## 수집과 표시

Prometheus는 15초마다 아래 endpoint를 scrape한다.

| job | target | endpoint |
| --- | --- | --- |
| `user-service` | `host.docker.internal:8080` | `/actuator/prometheus` |
| `collector-service` | `host.docker.internal:8082` | `/actuator/prometheus` |
| `ai-service` | `host.docker.internal:8083` | `/actuator/prometheus` |
| `notification-service` | `host.docker.internal:8084` | `/actuator/prometheus` |
| `notification-worker` | `host.docker.internal:8085` | `/actuator/prometheus` |
| `notification-routing` | `host.docker.internal:8086` | `/actuator/prometheus` |
| `story-service` | `host.docker.internal:8087` | `/actuator/prometheus` |

서비스 7개는 actuator 노출을 `health,prometheus`로 두고, `/actuator/prometheus`는 인증 없이 local 프로파일의 loopback listener로만 받는다. user-service, collector-service, ai-service를 scrape하는 목적은 "scrape 대상 down" 경보의 `up`이고, 세 서비스의 business metric은 이 결정의 범위가 아니다.

Grafana는 Docker network 안에서 `http://prometheus:9090` datasource를 사용한다. local 환경에서 브라우저는 Grafana `http://localhost:3000`, Prometheus `http://localhost:9094`로 접속한다.

현재 `Notification Overview` dashboard는 다음 패널을 제공한다.

- request 결과: source/channel/result별 초당 처리량
- outbox publish 결과: published/failed 초당 처리량
- dispatch 결과: channel/result별 초당 처리량
- sender 결과: channel/result별 초당 처리량
- DLT persist 결과: persisted/persist_failed 초당 처리량

Grafana dashboard JSON은 UI 상태를 포함하는 표준 export 형식이다. 각 panel의 PromQL은 같은 파일의 `targets[].expr`에 정의한다.

## 경보

경보는 Grafana alerting으로 낸다. 규칙, contact point, notification policy는 `infra/grafana/provisioning/alerting/`의 file provisioning으로 등록하고, 규칙 그룹 하나를 1분마다 평가한다.

| 규칙 | query | 조건 | `for` | `noDataState` | `execErrState` |
| --- | --- | --- | --- | --- | --- |
| scrape 대상 down | `up` | 1 미만 | 2m | `Alerting` | `Alerting` |
| 발송 DEAD | `sum by (channel) (((kachi_notification_dispatch_total{result="dead"} and on (job, instance) (process_uptime_seconds < 300)) > 0) or increase(kachi_notification_dispatch_total{result="dead"}[5m]))` | 0 초과 | 0s | `OK` | `Error` |
| 회수 DEAD | `sum(((kachi_notification_processing_recovery_total{result="dead"} and on (job, instance) (process_uptime_seconds < 300)) > 0) or increase(kachi_notification_processing_recovery_total{result="dead"}[5m]))` | 0 초과 | 0s | `OK` | `Error` |
| DLT 도착 | `sum(((kachi_notification_dlt_persist_total and on (job, instance) (process_uptime_seconds < 300)) > 0) or increase(kachi_notification_dlt_persist_total[5m]))` | 0 초과 | 0s | `OK` | `Error` |

- 비교는 PromQL이 아니라 Grafana의 threshold 식에 둔다. PromQL에 `up == 0`이나 `> 0`을 쓰면 정상일 때 결과가 비어 NoData가 된다.
- 값이 없는 경우(Prometheus 정지, scrape 대상 소멸)는 "scrape 대상 down" 규칙 하나가 맡는다.
- DLT 도착을 따로 본다. 재시도를 다 쓰거나 준비되지 않은 채 DLT로 간 건은 DEAD 상태가 되지 않아 발송 DEAD metric에 잡히지 않는다.
- notification-service outbox는 DEAD metric이 없어 경보 대상이 아니다.
- counter 규칙 셋의 식은 series마다 프로세스가 뜬 지 5분이 안 됐고 counter가 0보다 크면 counter의 지금 값을, 그 밖에는 5분 증가분을 쓴다(`((m and on (job, instance) (process_uptime_seconds < 300)) > 0) or increase(m[5m])`).
  - notification-worker는 뜬 직후에 회수 tick과 listener를 돌린다. 그때 난 DEAD는 첫 scrape에서 값 1 이상으로 처음 보이고 `increase()`만으로는 세지 못한다. counter는 프로세스 기동 때 0에서 시작하므로 기동 5분 안의 값은 그 5분 안의 증가분과 같다.
  - 값이 0인 series는 지금 값 쪽에서 뺀다. 같은 instance에서 프로세스가 다시 뜨면 새 프로세스의 값 0이 직전 프로세스의 5분 증가분을 가린다.
  - 새 series를 5분 전 표본의 유무(`m unless m offset 5m`)로 가리지 않는다. scrape가 잠깐 실패하면 쌓여 있던 값이 경보로 나오고, 정지 직후 다시 띄우면 이전 프로세스의 표본이 남아 있어 새 값을 놓친다.
  - Grafana가 평가하지 않는 동안 위 5분을 벗어난 값과 증가는 경보로 나오지 않는다.
  - 첫 scrape 전에 counter를 올린 프로세스가 다음 평가 전에 다시 뜨면 그 값은 경보로 나오지 않는다.
- 경보가 읽는 counter series 9개는 notification-worker가 기동 때 0으로 등록한다. 기동 5분 뒤에 처음 기록되는 series가 값 1로 생기면 `increase()`가 그 건을 세지 못한다.
  - 대상: `kachi.notification.dispatch`의 channel 6개(`status=DEAD`, `classification=NON_RETRYABLE`, `result=dead`), `kachi.notification.processing.recovery`의 `result=dead`, `kachi.notification.dlt.persist`의 `result=persisted`와 `result=persist_failed`.
- contact point는 Slack incoming webhook 하나다. 주소는 필수 env `GRAFANA_ALERT_SLACK_WEBHOOK_URL`에서 받는다(ADR 005).
- contact point는 kachi 발송 경로를 거치지 않는다. 경보가 감시하는 대상에 그 경로가 들어 있다.
- 경보 본문은 Grafana 기본 template이고 규칙 이름, 그 series의 label 전부, annotation, 식의 값이 들어간다. 수신자 id와 주소는 metric tag에 없어 본문에 실리지 않는다.
- notification policy는 기본 receiver 하나이고 `group_by`는 `grafana_folder`와 `alertname`이다.
- `repeat_interval`은 4시간이다. 해소되지 않은 경보의 재알림은 이 반복 간격이 맡는다.

## 범위와 다음 확장

1차는 notification 업무 흐름의 결과와 처리 시간을 관측한다. JVM/host resource, trace, 구조화 log는 별도 요구가 생길 때 추가한다.

ai-service의 story 요약은 backlog와 oldest age gauge, 소비 그룹 lag, 경보를 둔다. 지표와 경보 조건은 ADR 034가 정하고, 그 지표와 경보는 미구현이다.

상태별 backlog gauge를 추가할 때는 Prometheus scrape마다 MongoDB를 조회하지 않는다. scheduler 또는 별도 refresh 작업이 상태 count와 oldest age를 주기적으로 계산하고, Prometheus는 마지막 계산값만 읽는다.

## 로컬 파일

| 파일 | 역할 |
| --- | --- |
| `infra/docker-compose.observability.yml` | Prometheus와 Grafana local 실행 |
| `infra/prometheus/prometheus.yml` | scrape job과 target 설정 |
| `infra/grafana/provisioning/datasources/datasources.yaml` | Prometheus datasource 자동 등록 |
| `infra/grafana/provisioning/dashboards/dashboards.yaml` | dashboard JSON 파일 자동 등록 |
| `infra/grafana/provisioning/alerting/` | 경보 규칙 그룹, Slack contact point, notification policy를 한 파일씩 자동 등록 |
| `infra/grafana/dashboards/notification-overview.json` | Notification Overview panel과 PromQL |

포트와 local network 경계는 [포트 구성](../포트-구성.md)을 따른다.

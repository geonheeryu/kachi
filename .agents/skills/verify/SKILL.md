---
name: verify
description: 커밋 범위의 바뀐 경로로 검증 요건(service, harness, none)을 정하고, service면 인프라와 바뀐 서비스를 로컬에서 띄워 바뀐 흐름을 실제 요청으로 한 번 일으킨 뒤 e2e를 돈다. 커밋을 리뷰에 올리기 전, `verify.fast`가 통과한 뒤에 쓴다.
---

$ARGUMENTS

인자는 검증할 커밋 범위이고 `<시작>..<끝>` 꼴로 받는다. 없으면 `origin/main..HEAD`다. 끝나면 `verify: <요건> <pass|fail>` 줄로 호출자에게 돌려준다. 요건이 둘 이상이면 요건마다 한 줄이다.

## 1. 바뀐 경로

```sh
git fetch origin
git log --diff-merges=first-parent --name-only --format= origin/main..HEAD --not origin/main | sort -u
```

- 인자로 범위를 받았으면 `origin/main..HEAD` 자리에 그 범위를 넣는다. `<시작>...<끝>` 꼴이면 `git log`가 `<시작>`에만 있는 커밋의 경로까지 세므로 `..`로 바꿔 넣는다.
- `--diff-merges=first-parent`는 병합 커밋을 첫 부모와 비교한 경로로 센다.
- `--not origin/main`은 `main`에서 들어온 커밋을 뺀다. 2회차부터는 범위의 시작이 `origin/main`이 아니다.

## 2. 요건

요건은 아래 명령이 한 줄에 하나씩 출력한 값이다. 세션이 요건을 고르거나 낮추지 않는다.

```sh
"$(git rev-parse --git-path hooks)/review_gate.py" requirements origin/main..HEAD
```

- 인자로 범위를 받았으면 `origin/main..HEAD` 자리에 그 범위를 넣는다. `<시작>...<끝>` 꼴은 `..`로 바꿔 넣는다.
- 훅 디렉터리에 설치된 사본을 부른다. pre-push의 gate가 같은 사본으로 커밋마다 요건을 계산한다.
- `review_gate.py`가 없으면 `pr-review` 스킬의 "훅 설치 확인" 절을 먼저 한다.
- 요건이 둘 이상이면 모두 한다.
- `none`이면 아무것도 돌리지 않고 `verify: none pass`를 돌려준다.

## 3. harness

`harness.json`의 `verify.harness`를 돈다.

```sh
(cd scripts/harness/tests && PYTHONPATH=.. python3 -m unittest -q)
```

## 4. service

### 4.1 전제

```sh
python3 scripts/harness/preflight.py
```

- Docker가 응답하지 않거나 이 검사가 실패하면 `verify: service fail`로 끝낸다. `none`으로 바꾸거나 건너뛰지 않는다.
- Gradle 데몬이 Docker 설정 전에 떠 있었으면 `./gradlew --stop` 뒤 다시 한다(`docs/user-intervention.md` 2번).

### 4.2 띄울 서비스

바뀐 경로가 속한 모듈로 정한다.

- 서비스 모듈(`user-service`, `gateway`, `collector-service`, `story-service`, `ai-service`, `notification-service`, `notification-worker`, `notification-routing`)이 바뀌었으면 그 서비스다.
- 계약·core 모듈(`*-contract`, `notification-core`)이 바뀌었으면 그 모듈을 의존하는 서비스다.
  ```sh
  rg -l 'project\(":<모듈>"\)' --glob '*/build.gradle.kts'
  ```
- 서비스·계약·core 모듈 밖의 경로(`infra/`, 빌드 파일, `e2e-test/`, `experiments/`, `.env.example`)만 바뀌었으면 띄울 서비스는 없고 4.4의 e2e만 돈다. `infra/`의 compose 파일이 바뀌었으면 그 파일의 컨테이너를 4.3처럼 띄워 healthy인지 본다.
- `infra/mongo/*.js`가 바뀌었으면 `./scripts/infra.sh mongo start` 뒤 그 스크립트를 적용하고, 스크립트가 만드는 index가 대상 DB에 있는지 `getIndexes()`로 본다.
  ```sh
  docker exec -i kachi-mongo mongosh --quiet --eval "$(cat infra/mongo/notification-indexes.js)"
  docker exec -i kachi-mongo mongosh --quiet --eval "$(cat infra/mongo/ai-indexes.js)"
  ```
  - 스크립트를 stdin(`< 파일`)으로 넣지 않는다. mongosh가 줄 단위로 읽어 여러 줄 문장이 SyntaxError가 되는데도 종료 코드는 0이다.
  - notification-service, ai-service는 local 프로파일의 `auto-index-creation: true`로 같은 index를 기동 때 만든다. 이 둘을 띄우는 검증에서는 스크립트를 따로 적용하지 않는다.

### 4.3 인프라와 서비스 기동

서비스마다 필요한 인프라 대상, 포트, 먼저 떠야 하는 것은 다음과 같다.

| 서비스 | `infra.sh` 대상 | 포트 | 먼저 떠야 하는 것 |
| --- | --- | --- | --- |
| user-service | `user` | 8080 | 없음 |
| gateway | `redis` | 8088(health는 8089) | user-service |
| collector-service | `collector`, `kafka` | 8082 | user-service |
| story-service | `story` | 8087 | `./scripts/infra.sh tei start`로 받은 TEI 가중치(`docs/user-intervention.md` 3번) |
| ai-service | `ai` | 8083 | user-service, Ollama(`docs/전체-사이클-스모크.md` 전제 절) |
| notification-service | `notification` | 8084 | 없음 |
| notification-worker | `notification` | 8085 | user-service |
| notification-routing | `notification` | 8086 | user-service |

```sh
./scripts/infra.sh <대상> start                 # docker compose up -d --wait
./scripts/app.sh <서비스> start                  # ./gradlew --no-daemon :<서비스>:bootRun, 로그는 logs/<서비스>.log
curl -s localhost:<포트>/actuator/health         # {"status":"UP"}가 나올 때까지 다시 부른다
```

- 띄우기 전에 `docker ps --format '{{.Names}}'`로 이미 떠 있던 컨테이너(`kachi-mongo` 꼴)를, `./scripts/app.sh <서비스> status`로 이미 떠 있던 서비스를 적어 둔다. 4.5에서 그것은 내리지 않는다.
- `.env.local`과 `.env`는 `app.sh`와 `infra.sh`가 읽는다. 값이 없어 기동이 실패하면 `verify: service fail`이다.

### 4.4 바뀐 흐름 일으키기

바뀐 코드가 받는 입력을 실제로 한 번 넣고 결과를 본다. 무엇을 넣었고 무엇을 봤는지 한 줄씩 적는다.

- HTTP로 들어오는 흐름은 그 API를 `curl`로 부르고 응답 본문을 본다.
  - 예: `curl -s -X POST localhost:8082/api/v1/admin/collections/news -H @<(printf 'Authorization: Bearer %s' "$(./scripts/admin-token.sh)") -H 'Content-Type: application/json' -d '{"keywords":["nvidia"]}'`
- Kafka로 들어오는 흐름은 앞 서비스의 API로 그 레코드를 만들게 하거나, 계약 모듈(`*-contract`)의 타입대로 레코드를 직접 넣는다.
  ```sh
  docker exec -i kachi-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic <토픽>
  ```
- 스케줄로 도는 흐름은 그 작업을 한 번 돌리는 API를 부른다.
  - 예: `curl -s -X POST localhost:8083/api/v1/admin/ai/story-summaries/run -H @<(printf 'Authorization: Bearer %s' "$(./scripts/admin-token.sh)")`
- 결과는 응답, 저장된 문서, 로그 줄로 본다.
  - 저장된 문서: `docker exec -i kachi-mongo mongosh --quiet <DB> --eval '<쿼리>'`
  - notification-routing의 저장된 행: `docker exec -i kachi-mysql sh -c 'MYSQL_PWD="$NOTIFICATION_ROUTING_MYSQL_PASSWORD" mysql -u kachi_notification_routing kachi_notification_routing' <<<'<쿼리>'`
  - 로그: `rg '<찾을 문구>' logs/<서비스>.log`
- 서비스마다 부를 API, 확인할 컬렉션과 로그 문구는 `docs/전체-사이클-스모크.md`의 확인 절차에 있다.

그다음 e2e를 돈다.

```sh
./gradlew :e2e-test:e2eTest
```

### 4.5 정리

4.3에서 이 스킬이 띄운 것만 내린다.

```sh
./scripts/app.sh <서비스> stop
./scripts/infra.sh <mysql|redis|mongo|kafka|qdrant|tei> stop
```

- 컨테이너는 하나씩 고르는 대상으로 내린다. 묶음 대상(`user`, `notification`, `story` 등)으로 내리면 이미 떠 있던 컨테이너까지 내린다.

## 5. 실패 처리

- 같은 검사가 연속 3회 실패하면 더 고치지 않고 멈춘다. 실패한 명령과 출력을 사용자에게 올린다.
- flaky 테스트에 sleep, 재시도, skip을 넣지 않는다. 규칙은 `docs/테스트전략.md`의 flaky 테스트 절이다.

## 6. 결과 기록

PR 본문의 `## 테스트` 절에 적는다.

- 돌린 명령과 결과
- 일으킨 요청과 확인한 결과
- 돌리지 못한 것과 그 이유

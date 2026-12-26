# 알림 저장소의 MySQL 접근 방식 비교 (R2DBC, JDBC + platform thread, JDBC + virtual thread)

알림 저장소를 MySQL로 옮길 때 코루틴·WebFlux 서비스가 MySQL을 어떻게 부를지 정하기 위한 실험이다. 같은 SQL과 같은 트랜잭션을 세 방식으로 실행해 처리량, 지연, 자원, 취소 뒤의 상태를 비교한다.

| 방식 | 구성 |
| --- | --- |
| `r2dbc` | r2dbc-pool, `TransactionalOperator`, `DatabaseClient`, 코루틴 |
| `jdbc-platform` | HikariCP, `TransactionTemplate`, `JdbcTemplate`, 커넥션 수만큼의 전용 platform thread dispatcher |
| `jdbc-virtual` | HikariCP, `TransactionTemplate`, `JdbcTemplate`, 호출마다 virtual thread를 만드는 dispatcher |

## 전제

- SQL 문장(`Sql.kt`), 트랜잭션 경계, 격리 수준(MySQL 기본값 REPEATABLE READ), 커넥션 수는 세 방식이 같다. 두 풀 모두 크기를 고정하고 미리 채운다.
- 격리 수준은 클라이언트가 바꾸지 않는다. 실행마다 세션이 보고한 값을 결과의 `session.description`에 남긴다.
- 저장소를 부르는 쪽은 세 방식이 같다. 기본은 `Dispatchers.Default`의 코루틴이고, `listener` 조건은 worker의 Kafka listener처럼 전용 platform thread가 작업마다 `runBlocking`을 연다.
- 선점은 `NotificationMongoPersistenceAdapter`의 `claimFromPublished`를, 확정은 `NotificationMongoDispatchPersistenceAdapter`의 `saveFinalizedIfProcessingClaimMatches`를 옮긴 것이다. 각각 조건부 UPDATE 하나와 이력 INSERT 하나를 한 트랜잭션에 한다.
- 테이블은 알림, 상태 이력, outbox 셋이고 실행마다 다시 만든다.

### 라이브러리

버전은 루트 `build.gradle.kts`와 같은 Spring Boot 4.0.6 BOM을 따른다. `io.asyncer:r2dbc-mysql`도 이 BOM이 1.4.1로 관리한다.

| 라이브러리 | 버전 |
| --- | --- |
| `io.asyncer:r2dbc-mysql` | 1.4.1. `R2DBC_MYSQL_VERSION=1.4.3 ./scripts/run.sh build`로 바꿔 잴 수 있다 |
| `io.r2dbc:r2dbc-pool` | 1.0.2.RELEASE |
| `com.mysql:mysql-connector-j` | 9.7.0 |
| `com.zaxxer:HikariCP` | 7.0.2 |
| `spring-r2dbc`, `spring-jdbc` | 7.0.7 |
| `kotlinx-coroutines` | 1.10.2 |

### 결과를 읽을 때 고려할 설정

| 설정 | 값 | 영향 |
| --- | --- | --- |
| 트랜잭션당 서버 문장 | `r2dbc` 4개(BEGIN, UPDATE, INSERT, COMMIT), JDBC 3개 | HikariCP `autoCommit=false`라 JDBC에는 BEGIN이 없다. Spring Boot 기본값인 `true`에서는 JDBC가 5개다(`--hikari-auto-commit true`) |
| prepared statement | 셋 다 클라이언트가 값을 채우는 text protocol | 두 드라이버의 기본값이다 |
| TLS | 끔 | user-service의 로컬 접속과 같다 |
| `tcpNoDelay` | 켬 | r2dbc-mysql의 기본값은 끔이고 Connector/J의 기본값은 켬이다 |
| 커넥션 획득 제한 시간 | 30초 | HikariCP의 기본값이다. r2dbc-pool의 기본값은 제한 없음이다(`--acquire-timeout-millis 0`) |
| MySQL 데이터 위치 | tmpfs | fsync 비용이 거의 없어 클라이언트의 차이가 크게 보인다. `DB_ACCESS_STORAGE=disk`는 컨테이너의 디스크에 쓴다 |

## 방법

### 시나리오

| 시나리오 | 내용 | 조건 |
| --- | --- | --- |
| `dispatch` | 알림 하나를 선점하고 이어서 확정 | 코루틴 10, 64, 512에 커넥션 10. 코루틴 64에 커넥션 30 |
| `listener` | `dispatch`를 listener 방식으로 부름 | thread 1, 10에 커넥션 10 |
| `read` | 트랜잭션 없이 알림의 상태 하나를 조회 | 코루틴 64에 커넥션 10 |
| `hold` | 선점과 확정 사이에 `delay` 300ms. 기다리는 동안 커넥션을 쥐지 않는다 | 코루틴 64, 512에 커넥션 10 |
| `batch` | `FOR UPDATE SKIP LOCKED`로 outbox 50건을 가져와 outbox, 알림, 이력을 한 트랜잭션에 확정 | 코루틴 4, 커넥션 10 |
| `cancel` | 작업을 시작하고 다른 스레드에서 무작위 시점에 취소하기를 되풀이 | 코루틴 16, 커넥션 10 |

`listener`와 `read`는 본 측정의 결과를 본 뒤에 더한 조건이다.

### 취소의 종류

| 종류 | 취소되는 작업 | 취소 시점 | 출처 |
| --- | --- | --- | --- |
| `query` | 트랜잭션 없는 조회 하나 | 0~1ms | [r2dbc-mysql #347](https://github.com/asyncer-io/r2dbc-mysql/issues/347)의 시작 직후 취소 |
| `dispatch` | 선점과 확정 | 0~10ms | 발송 경로의 DB 작업 |
| `multi` | SELECT 둘, INSERT 다섯, COMMIT | 0~40ms | [r2dbc-mysql #354](https://github.com/asyncer-io/r2dbc-mysql/issues/354)의 요청 모양과 동시 수 16 |
| `nested` | 느린 조회가 취소되면 catch 안에서 `REQUIRES_NEW` 트랜잭션으로 이력 추가 | 0~60ms | [spring-framework #35774](https://github.com/spring-projects/spring-framework/issues/35774) |

JDBC의 `nested`에서는 catch가 실행되지 않는다. 코루틴 취소가 진행 중인 blocking 조회를 끊지 않아 예외가 나지 않기 때문이다. 결과의 취소 표에서 JDBC의 `nested`는 느린 조회의 취소만 잰 값이다.

취소를 멈추고 최대 5초를 기다린 뒤 다음을 본다.

- 풀에 돌아오지 않은 커넥션 수(`leakedConnections`). 빌려 간 채인 것과, [r2dbc-mysql #349](https://github.com/asyncer-io/r2dbc-mysql/issues/349)처럼 닫히는 중에 걸린 것(`stranded`)을 더한다.
- `information_schema.innodb_trx`에 남은 트랜잭션 수(`openInnodbTransactions`).
- `performance_schema`에서 끝나지 않은 트랜잭션 수(`activeTransactions`). BEGIN만 하고 테이블을 읽지 않은 트랜잭션은 `innodb_trx`에 나오지 않는다.
- 커넥션 수만큼 동시에 연 정상 트랜잭션이 5초 안에 끝난 수(`probe`). 그 뒤의 풀 상태는 `poolAfterProbe`다.

취소 지연(`cancelToFinish`)은 `cancel()` 호출부터 코루틴이 끝날 때까지의 시간이다. JDBC는 취소가 진행 중인 blocking 호출을 끊지 못해 그 호출이 끝나야 코루틴도 끝난다. `commitsUnseenByCaller`는 DB에는 commit됐지만 호출자는 취소로 받은 트랜잭션 수다.

### 측정값

| 값 | 재는 방법 |
| --- | --- |
| 처리량, p50·p95·p99 | 측정 구간 안에 끝난 작업만 센다. `hold`의 지연에서 300ms 대기는 뺀다 |
| CPU | 프로세스 CPU 시간. 부하를 만드는 코루틴의 몫이 들어 있다 |
| 최대 스레드 수 | JMX의 최대 스레드 수. virtual thread는 세지 않는다 |
| heap | 100ms마다 읽은 사용량의 최댓값과, 끝난 뒤 GC를 하고 읽은 값. RSS는 heap 밖의 메모리까지 든다 |
| 정합성 | 상태별 행 수, 이력 행 수, 발송 횟수의 합, 호출자가 센 전이 수가 서로 맞는지 |

실행 하나가 JVM 하나다. 예열 10초를 버리고 20초를 잰다(`batch`, `read`, `cancel`은 5초와 15초). 테이블을 준비한 뒤 60초가 넘거나, 준비까지 합쳐 180초가 넘으면 `status: deadline`을 남기고 끝낸다. 회차마다 모든 조건과 방식을 한 번씩 넣고 그 안에서 순서를 섞는다.

## 판정 기준

처리량과 지연을 재기 전에 정한 기준이다. 취소 안전성(2번)은 작은 값으로 돌린 smoke에서 `r2dbc`의 커넥션이 돌아오지 않는 것을 본 뒤에 적었다.

1. **유효성.** `dispatch`, `hold`, `batch`는 `status: ok`인 실행만 쓴다. 한 조건에서 5회 가운데 하나라도 `invalid`나 `deadline`이면 원인을 찾은 뒤 그 조건을 다시 잰다. `cancel`은 취소가 한 번도 없었거나 준비한 행을 먼저 다 쓴 실행이 `invalid`다. `cancel`의 이 기준은 본 측정 뒤에 더했고, 원본의 취소 수로 다시 보아도 해당하는 실행은 없다.
2. **취소 안전성.** `query`, `dispatch`, `multi`에서 돌아오지 않은 커넥션, 끝나지 않은 트랜잭션, 실패한 확인 쿼리, 정합성 위반이 한 번이라도 나온 방식은 그대로는 쓰지 않는다. 막는 코드를 넣고 같은 조건을 5회 다시 재서 모두 0이면 다시 후보가 된다.
3. **`nested`의 쓰임.** `DispatchNotificationService`에는 취소를 잡아 새 트랜잭션을 여는 코드가 없으므로 탈락 사유로 쓰지 않는다. 증상이 나오면 그 모양을 금지하는 규칙이 필요한지 정하는 데 쓴다.
4. **성능.** 5회의 최솟값과 최댓값 범위가 겹치지 않고 중앙값 차이가 10% 이상일 때만 차이로 본다. 처리량, p99, 작업당 CPU를 `hold` 코루틴 512, `dispatch` 코루틴 64, `batch` 순으로 본다.
5. **JDBC의 취소 지연.** 합격선을 두지 않고 p99를 적는다. 서비스 종료 대기 시간과 `withTimeout` 값에 견주어 정한다.
6. **차이가 없을 때.** 2번을 통과한 방식들 사이에 4번의 차이가 없으면 이 실험은 방식을 고르지 않는다. 드라이버의 유지보수 상태와 트랜잭션 코드의 모양을 놓고 따로 정한다.

`commitsUnseenByCaller`는 탈락 사유가 아니다. commit 응답을 받기 전에 취소되는 경우는 세 방식에 모두 있으므로, 고른 방식에서 stale 회수가 처리해야 하는 양으로 읽는다.

## 실행

Docker와 Java 21이 필요하다. 독립 Gradle 빌드라 루트 `./gradlew test`에 들어가지 않는다.

```sh
./scripts/run.sh build
./scripts/run.sh up                  # MySQL 8.0, 127.0.0.1의 빈 포트
./scripts/run.sh smoke               # 모든 조건을 작은 값으로 한 번씩
./scripts/run.sh bench               # 조건 11개 x 방식 3개를 5회씩, 실행 165번
./scripts/run.sh report "$HOME/.local/state/experiments/notification-db-access/bench-<시각>/runs.jsonl"
./scripts/run.sh down
```

- 시나리오를 나누어 재려면 `SCENARIOS="dispatch hold" REPEATS=5 ./scripts/run.sh bench`처럼 고른다.
- 중간에 멈춘 측정은 `./scripts/run.sh bench <결과 디렉터리>`로 이어서 한다. 기록이 있는 실행은 건너뛴다.
- 드라이버 버전, 저장 위치, `autoCommit`을 바꾸면 새 결과 디렉터리에 잰다.
- 커밋된 계획을 그대로 다시 돌리려면 `results/<이름>.plan.txt`를 새 결과 디렉터리에 `plan.txt`로 복사하고 `./scripts/run.sh bench <결과 디렉터리>`를 실행한다. 계획에 옵션이 다 들어 있고, 드라이버 버전은 `build`, 저장 위치는 `up`에서 정한다.
- 모든 실행에 붙일 옵션은 `EXTRA`로 준다.
  - 예: `EXTRA="--hikari-auto-commit true" SCENARIOS=dispatch ./scripts/run.sh bench`
- 한 번만 돌리려면 `./scripts/run.sh run --run-id x --variant r2dbc --scenario dispatch --output <파일>`을 쓴다. 옵션 이름은 `Settings.kt`에 있다.

측정은 `$HOME/.local/state/experiments/notification-db-access/`에 쓴다. 집계의 입력인 `runs.jsonl`과 `plan.txt`는 `results/`에 `<이름>.jsonl`, `<이름>.plan.txt`로 옮겨 커밋하고, `logs/`는 커밋하지 않는다. MySQL 비밀번호는 `up`이 무작위로 만들어 컨테이너 환경변수로만 넘긴다. 데이터는 `down`과 함께 사라진다.

## 결과

2026-12-25에 쟀다. 원본은 `bench-20261225`(seed 20261225)이고 조건별 집계는 `results/`에 있다. 본 측정의 실행 165번이 모두 끝났다. 표의 값은 5회의 중앙값, 괄호는 최솟값과 최댓값이다.

### 판정

**`jdbc-platform`을 고르고 HikariCP의 `autoCommit`을 `false`로 둔다.**

- **취소 안전성(기준 2).** `query`, `dispatch`, `multi`에서 JDBC 두 방식은 30회 모두 증상이 없다. `r2dbc`는 15회 가운데 13회에서 증상이 나왔고, 후보로 되돌리는 재측정은 하지 않았다. 아래 성능 차이가 남아 결론을 바꾸지 않기 때문이다.
- **성능(기준 4).** `jdbc-platform`의 작업당 CPU는 `r2dbc`의 43~53%다. `dispatch`와 `batch`의 처리량도 더 높지만, `dispatch`의 차이는 대부분 `autoCommit=false`로 줄어든 문장 수에서 온다. `hold` 코루틴 512의 처리량 차이는 8%라 차이로 보지 않는다.
- **worker의 호출 방식.** Kafka listener처럼 `runBlocking`으로 불러도 순서가 같다. listener thread 10에서 `jdbc-platform`의 처리량은 `r2dbc`의 1.6배이고 작업당 CPU는 43%다.
- **`autoCommit=false`의 비용.** 트랜잭션 없는 조회는 커넥션을 돌려줄 때 ROLLBACK이 붙어 문장이 2개가 되고 처리량이 `autoCommit=true`의 53%로 준다. worker가 알림 한 건을 발송할 때 쓰기 트랜잭션이 둘(선점, 확정)이라 `false`를 고른다. 조회가 대부분인 서비스에는 이 판정을 옮기지 않는다.
- **platform thread와 virtual thread.** 처리량은 차이가 없다. `jdbc-virtual`은 작업당 CPU가 11~81% 더 들고, 취소 지연의 p99가 1.4~2.0배다.

### 처리량, 지연, CPU

| 조건 | 방식 | 처리량(건/s) | p99(ms) | CPU(us/작업) |
| --- | --- | --- | --- | --- |
| `hold` 코루틴 512, 커넥션 10 | `jdbc-platform` | 1,620 (1,617~1,634) | 35 (33~50) | 311 (304~315) |
| | `jdbc-virtual` | 1,626 (1,618~1,632) | 45 (41~54) | 426 (418~431) |
| | `r2dbc` | 1,491 (1,452~1,504) | 82 (74~98) | 591 (583~614) |
| `dispatch` 코루틴 64, 커넥션 10 | `jdbc-platform` | 2,433 (2,387~2,436) | 45 (43~46) | 247 (237~258) |
| | `jdbc-virtual` | 2,282 (2,214~2,290) | 49 (47~51) | 377 (371~397) |
| | `r2dbc` | 1,488 (1,474~1,495) | 63 (61~64) | 576 (571~598) |
| `dispatch` 코루틴 64, 커넥션 30 | `jdbc-platform` | 3,647 (3,616~3,674) | 33 (32~34) | 222 (219~228) |
| | `jdbc-virtual` | 3,466 (3,349~3,472) | 35 (34~36) | 306 (302~307) |
| | `r2dbc` | 2,380 (2,313~2,387) | 48 (46~50) | 480 (472~489) |
| `batch` 50건, 코루틴 4, 커넥션 10 | `jdbc-platform` | 23,167 (22,881~23,568) | 16 (15~16) | 981 (874~993) |
| | `jdbc-virtual` | 22,957 (22,163~23,068) | 16 (16~18) | 1,092 (1,088~1,115) |
| | `r2dbc` | 19,016 (18,220~20,517) | 18 (17~19) | 1,877 (1,553~1,926) |

- 최대 스레드 수는 커넥션 10에서 `jdbc-platform` 25~30개, `r2dbc` 34~40개다. 커넥션 30에서는 49개와 39개다. platform thread는 커넥션 수만큼만 는다.
- 코루틴을 64에서 512로 늘려도 처리량은 셋 다 그대로이고 지연만 는다. 동시에 도는 쿼리 수는 커넥션 수가 정한다.

### listener 방식과 단순 조회

커넥션은 10이다. 원본은 `listener-read-20261225`다.

| 조건 | 방식 | 처리량(건/s) | p99(ms) | CPU(us/작업) | 서버 문장/작업 |
| --- | --- | --- | --- | --- | --- |
| `listener` thread 1 | `jdbc-platform` | 287 (285~297) | 8.7 (8.3~8.7) | 850 (767~880) | 6 |
| | `jdbc-virtual` | 283 (278~289) | 8.7 (8.2~9.0) | 1,047 (951~1,087) | 6 |
| | `r2dbc` | 166 (164~167) | 13.2 (12.8~13.3) | 2,104 (2,074~2,166) | 8 |
| `listener` thread 10 | `jdbc-platform` | 2,459 (2,393~2,466) | 7.4 (7.3~8.5) | 258 (253~270) | 6 |
| | `jdbc-virtual` | 2,344 (2,313~2,355) | 7.7 (7.4~8.0) | 335 (332~342) | 6 |
| | `r2dbc` | 1,496 (1,471~1,500) | 10.6 (10.0~12.1) | 605 (595~618) | 8 |
| `read` 코루틴 64 | `jdbc-platform` | 8,929 (8,505~8,987) | 11.5 (10.6~11.9) | 87 (86~93) | 2 |
| | `jdbc-virtual` | 8,217 (8,213~8,228) | 15.6 (15.5~15.8) | 158 (156~158) | 2 |
| | `r2dbc` | 9,007 (8,969~9,056) | 10.0 (9.7~10.7) | 102 (101~103) | 1 |

HikariCP를 기본값인 `autoCommit=true`로 두고 `r2dbc`와 한 묶음으로 다시 쟀다. 원본은 `listener-read-autocommit2-20261225`다.

| 조건 | 방식 | 처리량(건/s) | p99(ms) | CPU(us/작업) | 서버 문장/작업 |
| --- | --- | --- | --- | --- | --- |
| `listener` thread 1 | `jdbc-platform` | 194 (192~214) | 11.1 (10.2~11.3) | 1,180 (985~1,210) | 10 |
| | `r2dbc` | 165 (163~167) | 13.5 (13.1~13.5) | 2,130 (2,045~2,166) | 8 |
| `listener` thread 10 | `jdbc-platform` | 1,584 (1,574~1,586) | 10.7 (10.5~11.0) | 371 (368~381) | 10 |
| | `r2dbc` | 1,493 (1,492~1,495) | 10.4 (10.0~10.5) | 604 (595~611) | 8 |
| `read` 코루틴 64 | `jdbc-platform` | 16,923 (16,886~16,983) | 6.1 (5.7~6.2) | 56 (56~57) | 1 |
| | `r2dbc` | 8,959 (8,942~9,002) | 10.4 (10.1~10.8) | 102 (101~104) | 1 |

- `listener`에서도 처리량 차이의 대부분은 문장 수에서 온다. `autoCommit=true`이면 thread 10의 차이는 6%라 차이로 보지 않는다.
- thread 1에서는 `autoCommit=true`여도 `jdbc-platform`의 처리량이 17% 높다.
- `autoCommit=true`에서 `jdbc-platform`의 작업당 CPU는 thread 1에서 `r2dbc`의 55%, thread 10에서 62%다.
- 단순 조회는 `autoCommit=true`이면 `jdbc-platform`의 처리량이 `r2dbc`의 1.9배다.

### 취소

취소 종류마다 5회를 합친 값이다.

| 취소 | 방식 | 증상이 나온 실행 | 취소 수 | 돌아오지 않은 커넥션 | 끝나지 않은 트랜잭션 | 취소 지연 p99(ms) |
| --- | --- | --- | --- | --- | --- | --- |
| `query` | `jdbc-platform` | 0/5 | 1,306,530 | 0 | 0 | 1.6 |
| | `jdbc-virtual` | 0/5 | 759,793 | 0 | 0 | 3.1 |
| | `r2dbc` | 5/5 | 2,940,657 | 50(전부) | 0 | 0.03 |
| `dispatch` | `jdbc-platform` | 0/5 | 202,196 | 0 | 0 | 4.1 |
| | `jdbc-virtual` | 0/5 | 188,843 | 0 | 0 | 5.8 |
| | `r2dbc` | 5/5 | 309,698 | 15 | 19 | 0.08 |
| `multi` | `jdbc-platform` | 0/5 | 41,336 | 0 | 0 | 7.1 |
| | `jdbc-virtual` | 0/5 | 39,096 | 0 | 0 | 12.0 |
| | `r2dbc` | 3/5 | 46,404 | 3 | 3 | 0.11 |
| `nested` | `jdbc-platform` | 0/5 | 24,942 | 0 | 0 | 66 |
| | `jdbc-virtual` | 0/5 | 16,000 | 0 | 0 | 131 |
| | `r2dbc` | 5/5 | 50,710 | 50(전부) | 0 | 3.3 |

- **트랜잭션의 일부만 남았다.** `r2dbc`의 `dispatch` 두 실행에서 상태는 바뀌었는데 이력이 없는 알림이 나왔다. 상태를 먼저, 이력을 나중에 세므로 세는 사이의 commit으로는 이력이 모자랄 수 없다. 집계는 `results/bench-20261225.md`의 마지막에 있다.
  - `r0062`: 선점 이력 280건과 발송 이력 72건이 모자란다.
  - `r0109`: 선점 이력 1건이 모자란다.
- `query`와 `nested`에서는 풀의 커넥션 10개가 모두 돌아오지 않아 뒤따른 정상 트랜잭션이 하나도 끝나지 않았다.
- JDBC의 취소는 진행 중인 호출이 끝날 때까지 기다린다. `jdbc-platform`의 `dispatch`에서 p99가 4.1ms라 서비스의 종료 대기 시간(30초)에 견주면 문제가 되지 않는다.
- 취소된 호출자가 모르는 commit은 세 방식 모두에 있다. stale 회수가 처리한다.

### 설정을 바꾼 확인

`dispatch` 코루틴 64, 커넥션 10을 5회씩 다시 쟀다. 원본은 `autocommit-20261225`, `disk-20261225`, `driver143-20261225`다.

| 바꾼 설정 | 방식 | 처리량(건/s) | p99(ms) | CPU(us/작업) | 서버 문장/작업 |
| --- | --- | --- | --- | --- | --- |
| HikariCP `autoCommit=true`(기본값) | `jdbc-platform` | 1,578 (1,572~1,579) | 62 (60~64) | 355 (349~365) | 10 |
| | `jdbc-virtual` | 1,479 (1,475~1,495) | 67 (65~67) | 540 (531~544) | 10 |
| | `r2dbc` | 1,486 (1,478~1,492) | 64 (62~66) | 573 (569~582) | 8 |
| MySQL 데이터를 디스크에 둠 | `jdbc-platform` | 1,133 (1,119~1,229) | 78 (75~87) | 429 (399~438) | 6 |
| | `jdbc-virtual` | 1,136 (1,103~1,268) | 86 (85~94) | 536 (520~549) | 6 |
| | `r2dbc` | 964 (909~978) | 90 (84~94) | 786 (775~803) | 8 |

- **`autoCommit=true`에서는 처리량의 차이가 없다.** `jdbc-platform`의 작업당 CPU만 38% 적다. 본 측정의 처리량 차이는 JDBC가 BEGIN과 autocommit 전환 문장을 보내지 않은 데서 나왔다.
- 디스크에 두면 fsync 비용이 더해져 처리량 차이가 39%에서 15%로 준다. 순서는 그대로다.
- `r2dbc-mysql` 1.4.3도 취소에서 커넥션을 잃는다. 증상은 `query` 5/5, `dispatch` 5/5, `multi` 4/5다. 상태와 이력이 어긋난 실행은 15회 가운데 없었다.

## 한계

- 부하를 만드는 코드와 재는 코드가 한 프로세스에 있고, 앞 작업이 끝나야 다음 작업을 시작한다. 정해진 속도로 들어오는 요청의 대기 시간은 담기지 않는다.
- 클라이언트는 macOS에서, MySQL은 같은 장비의 Docker VM에서 돈다. 네트워크 왕복이 긴 환경에서는 트랜잭션당 문장 수의 차이가 더 크게 나타난다.
- macOS에서 r2dbc-mysql은 Java NIO로 통신한다. Linux의 epoll은 재지 않는다.
- `cancel`은 초당 수천 번을 취소한다. 돌아오지 않은 커넥션 수를 운영에서의 발생 빈도로 읽을 수 없다.
- 취소는 `Dispatchers.Default`의 코루틴에서만 일으킨다. `listener` 방식으로 부르는 작업의 취소는 재지 않는다.
- JDBC의 취소는 `withContext`만 쓴다. 스레드를 interrupt하는 `runInterruptible`은 재지 않는다.

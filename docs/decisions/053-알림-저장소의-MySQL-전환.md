# 053. 알림 저장소의 MySQL 전환

> 미구현. 이슈 #231. 지금 동작은 docs/README-notification.md

## 배경

notification은 WebFlux와 비동기 발송에 맞춰 MongoDB reactive로 시작했다. ADR 017은 알림과 outbox를 한 트랜잭션에 저장하려고 replica set을 전제로 두었다. 그 뒤 요구사항이 늘었다.

- 관리자가 끝나지 못한 알림을 채널, 수신자, 기간, 사유로 찾아 다시 보낸다.
- 하루 100만 건을 90일 보관하고 지난 것은 버린다.
- 100만 건을 10분 안에 보내려고 할 일을 여러 건씩 가져간다.

이 ADR은 아래를 바꾼다.

- ADR 017 "트랜잭션 경계 원칙": notification이 함께 저장하는 것을 묶는 DB. 함께 저장하는 범위와 Kafka, Redis, 외부 HTTP를 트랜잭션 밖에 두는 것은 그대로다.
- ADR 005 "`mysql:8.0`": 이미지의 버전

## 결정

- notification-service, notification-worker, notification-routing은 MySQL에 저장한다. collector, story, ai는 MongoDB를 그대로 쓴다.
- 코루틴에서 JDBC를 전용 platform thread로 옮겨 부르고 HikariCP의 `autoCommit`은 끈다.
- MySQL 8.0은 2026년 4월에 지원이 끝나 8.4 LTS로 올린다.

SQL을 쓰는 도구는 ADR 063에 있다.

## 저장소 비교

| 필요한 것 | MongoDB(반려) | MySQL(고름) |
| --- | --- | --- |
| 여러 조건으로 찾기, 집계 | 알림 하나의 조건은 붙일 수 있다. 이력, outbox, DLT 메시지와 함께 찾거나 집계하려면 aggregation을 따로 짠다 | 조인과 집계를 SQL 한 문장으로 한다 |
| 90일이 지난 데이터 버리기 | TTL 인덱스가 한 건씩 지운다 | 날짜 파티션을 통째로 버린다 |
| 할 일을 여러 건씩 가져가기 | 한 건씩 원자적으로 가져간다 | `SELECT ... FOR UPDATE SKIP LOCKED`로 묶어서 가져간다 |
| 알림과 outbox를 함께 저장 | 여러 컬렉션의 트랜잭션에 replica set이 필요하다 | 기본 기능이다 |
| 여러 서버로 나누기 | 샤딩이 DB에 들어 있다 | 앱이나 별도 제품으로 나눈다 |
| reactive 드라이버 | MongoDB가 만든 드라이버를 쓴다 | 제조사가 만드는 reactive 드라이버를 쓰지 못한다 |
| 유일 제약 | 샤딩하지 않으면 제한이 없다. 샤딩하면 유일 인덱스가 샤드 키로 시작해야 한다([문서](https://www.mongodb.com/docs/manual/core/index-unique/)) | 파티션한 테이블의 모든 유일 키에 파티션 키가 들어가야 한다([문서](https://dev.mysql.com/doc/refman/8.4/en/partitioning-limitations-partitioning-keys-unique-keys.html)) |

성능은 까닭이 아니다. 두 DB를 같은 조건으로 재지 않았다.

## 접근 방식 비교

같은 MySQL 8.0에서 선점과 확정을 이어서 하는 작업을 쟀다(커넥션 10, 코루틴 64). JDBC 쪽은 Spring `JdbcTemplate`으로 SQL을 실행했다. MySQL의 데이터는 메모리(tmpfs)에 두었다. 디스크에 두면 JDBC와 platform thread가 초당 1,133건, R2DBC가 964건으로 차이가 준다. 전체 결과는 `experiments/notification-db-access/`에 있다.

| 안 | 처리량 | 작업당 CPU | 얻는 것 | 잃는 것 |
| --- | --- | --- | --- | --- |
| JDBC와 platform thread(고름) | 초당 2,433건 | 247us | 취소 시험 15회에서 돌아오지 않은 연결과 끝나지 않은 트랜잭션이 없었다 | 동시에 도는 쿼리 수만큼 스레드가 있어야 한다. 취소해도 진행 중인 호출이 끝날 때까지 기다린다(p99 4.1ms) |
| JDBC와 virtual thread(반려) | 초당 2,282건 | 377us | 스레드 수를 정하지 않아도 된다 | 처리량은 차이가 없고 CPU가 더 든다 |
| R2DBC(반려) | 초당 1,488건 | 576us | 지금의 reactive 코드를 덜 바꾼다 | 취소 시험 15회 가운데 13회에서 연결이 돌아오지 않거나 트랜잭션이 끝나지 않았다 |

- 고른 까닭은 취소했을 때의 안전과 CPU다. 처리량 차이는 대부분 `autoCommit`을 꺼서 줄어든 문장 수에서 오고, 켜 두면 R2DBC와 차이가 없다.
- 이벤트 루프는 JDBC를 부르는 스레드와 나뉘어 있어 막히지 않는다.
- `autoCommit`을 끄면 트랜잭션마다 이를 켜고 끄는 문장이 없어진다. 대신 트랜잭션 없는 조회에는 ROLLBACK이 하나 붙어, 조회만 하는 시험의 처리량이 켰을 때의 53%였다. 알림은 쓰기가 많아 끄는 쪽을 고른다. 조회가 대부분인 서비스에는 이 값을 옮기지 않는다.

## 결과

- 접수 중복을 막는 `requestId`의 유일 제약은 파티션하지 않는 테이블에 둔다.
- `autoCommit`이 꺼져 있어 트랜잭션 밖의 쓰기는 오류 없이 롤백된다. 쓰기는 모두 트랜잭션 안에서 한다.
- Spring 트랜잭션은 스레드에 묶인다. 트랜잭션을 열고 끝내는 일을 platform thread로 옮긴 블록 하나 안에서 하고, 그 안에서 suspend 함수를 부르지 않는다.
- 취소가 JDBC 호출을 끊지 못하므로 응답 없는 DB가 스레드를 모두 묶을 수 있다. 접속에 `socketTimeout`을 정한다.
- 샤딩이 필요해지면 DB의 기능이 아니라 앱이나 별도 제품으로 한다.
- 이미 쌓인 데이터는 옮기지 않는다.

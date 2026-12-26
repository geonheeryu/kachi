# 064. 알림 저장소는 JDBC를 전용 platform thread로 부름

> 미구현. 이슈 #231. 지금 동작은 docs/README-notification.md

## 배경

ADR 053은 알림 저장소를 MySQL로 옮긴다. notification의 세 서비스는 코루틴으로 돌고 MongoDB를 reactive 드라이버로 부른다. MySQL의 JDBC 드라이버는 부른 스레드를 결과가 올 때까지 막는다.

## 결정

- 코루틴에서 JDBC를 전용 platform thread로 옮겨 부른다.
- HikariCP의 `autoCommit`은 끈다.

## 접근 방식 비교

같은 MySQL 8.0에서 선점과 확정을 이어서 하는 작업을 쟀다(커넥션 10, 코루틴 64). JDBC 쪽은 Spring `JdbcTemplate`으로 SQL을 실행했다. MySQL의 데이터는 메모리(tmpfs)에 두었다. 디스크에 두면 JDBC와 platform thread가 초당 1,133건, R2DBC가 964건으로 차이가 준다. 전체 결과는 `experiments/notification-db-access/`에 있다.

| 안 | 처리량 | 작업당 CPU | 얻는 것 | 잃는 것 |
| --- | --- | --- | --- | --- |
| JDBC와 platform thread(고름) | 초당 2,433건 | 247us | 취소 시험 15회에서 돌아오지 않은 연결과 끝나지 않은 트랜잭션이 없었다 | 동시에 도는 쿼리 수만큼 스레드가 있어야 한다. 취소해도 진행 중인 호출이 끝날 때까지 기다린다(선점과 확정에서 p99 4.1ms) |
| JDBC와 virtual thread(반려) | 초당 2,282건 | 377us | 스레드 수를 정하지 않아도 된다 | 처리량은 차이가 없고 CPU가 더 든다 |
| R2DBC(반려) | 초당 1,488건 | 576us | 지금의 reactive 코드를 덜 바꾼다 | 취소 시험 15회 가운데 13회에서 연결이 돌아오지 않거나 트랜잭션이 끝나지 않았다 |

- 고른 까닭은 취소했을 때의 안전과 CPU다. 처리량 차이는 대부분 `autoCommit`을 꺼서 줄어든 문장 수에서 오고, 켜 두면 R2DBC와 차이가 없다.
- event loop는 JDBC를 부르는 스레드와 나뉘어 있어 막히지 않는다. ADR 012의 blocking JDBC를 직접 호출하지 않는 기준을 지킨다.
- `autoCommit`을 끄면 트랜잭션마다 이를 켜고 끄는 문장이 없어진다. 대신 트랜잭션 없는 조회에는 ROLLBACK이 하나 붙어, 조회만 하는 시험의 처리량이 켰을 때의 53%였다. 알림은 쓰기가 많아 끄는 쪽을 고른다. 조회가 대부분인 서비스에는 이 값을 옮기지 않는다.

## 결과

- 트랜잭션 밖의 쓰기는 오류 없이 롤백된다. 쓰기는 모두 트랜잭션 안에서 한다.
- Spring 트랜잭션은 스레드에 묶인다. 트랜잭션을 열고 끝내는 일을 platform thread로 옮긴 블록 하나 안에서 하고, 그 안에서 suspend 함수를 부르지 않는다.
- 취소가 JDBC 호출을 끊지 못하므로 응답 없는 DB가 스레드를 모두 묶을 수 있다. 접속에 `socketTimeout`을 정한다.
- 스레드를 기다리는 호출에는 HikariCP의 연결 대기 제한이 적용되지 않는다. 기다리는 호출의 수에 상한을 둔다.

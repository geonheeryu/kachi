# 053. 알림 저장소의 MySQL 전환

> 미구현. 이슈 #231. 지금 동작은 docs/README-notification.md

## 배경

notification은 WebFlux와 비동기 발송에 맞춰 MongoDB reactive로 시작했다. ADR 017은 알림과 outbox를 한 트랜잭션에 저장하려고 replica set을 전제로 두었다. 그 뒤 요구사항이 늘었다.

- 관리자가 끝나지 못한 알림을 채널, 수신자, 기간, 사유로 찾아 다시 보낸다.
- 하루 100만 건을 90일 보관하고 지난 것은 버린다.
- 100만 건을 10분 안에 보내려고 할 일을 여러 건씩 가져간다.

이 ADR은 아래를 바꾼다.

- ADR 017 "트랜잭션 경계 원칙": notification이 함께 저장하는 것을 묶는 DB. 함께 저장하는 범위와 Kafka, Redis, 외부 HTTP를 트랜잭션 밖에 두는 것은 그대로다. collector, story, ai에는 그 절이 그대로 적용된다.
- ADR 005 "결정": notification이 쓰는 DB와 MySQL 이미지의 버전. compose를 나누는 방식은 그대로다.
- ADR 005 "`mysql:8.0`": 이미지의 버전
- ADR 027 "notification-routing은 독립 모듈이자 독립 프로세스다", "운영 제약": `routing_jobs`를 저장하는 DB와 unique 제약을 만드는 방법. 데이터베이스 이름과 나머지는 그대로다.

## 결정

- notification-service, notification-worker, notification-routing은 MySQL에 저장한다. collector, story, ai는 MongoDB를 그대로 쓴다.
- MySQL 8.0은 2026년 4월에 지원이 끝나 user-service와 함께 쓰는 서버를 8.4 LTS로 올린다.

코루틴에서 MySQL을 부르는 방식은 ADR 064, SQL을 쓰는 도구는 ADR 063에 있다.

## 저장소 비교

| 필요한 것 | MongoDB(반려) | MySQL(고름) |
| --- | --- | --- |
| 여러 조건으로 찾기, 집계 | 알림 하나의 조건은 붙일 수 있다. 이력, outbox, DLT 메시지와 함께 찾거나 집계하려면 aggregation을 따로 짠다 | 조인과 집계를 SQL 한 문장으로 한다 |
| 90일이 지난 데이터 버리기 | TTL 인덱스가 한 건씩 지운다 | 날짜 파티션을 통째로 버린다 |
| 할 일을 여러 건씩 가져가기 | 한 건씩 원자적으로 가져간다 | `SELECT ... FOR UPDATE SKIP LOCKED`로 묶어서 가져간다 |
| 알림과 outbox를 함께 저장 | 여러 컬렉션의 트랜잭션에 replica set이 필요하다 | 기본 기능이다 |
| 여러 서버로 나누기 | sharding이 DB에 들어 있다 | 앱이나 별도 제품으로 나눈다 |
| reactive 드라이버 | MongoDB가 만든 드라이버를 쓴다 | 제조사가 만드는 reactive 드라이버를 쓰지 못한다 |
| unique 제약 | sharding하지 않으면 제한이 없다. sharding하면 unique index가 shard key로 시작해야 한다([문서](https://www.mongodb.com/docs/manual/core/index-unique/)) | 파티션한 테이블의 모든 unique key에 파티션 키가 들어가야 한다([문서](https://dev.mysql.com/doc/refman/8.4/en/partitioning-limitations-partitioning-keys-unique-keys.html)) |

성능은 까닭이 아니다. 두 DB를 같은 조건으로 재지 않았다.

## 결과

- 접수 중복을 막는 `requestId`의 unique 제약은 파티션하지 않는 테이블에 둔다. 이 테이블은 날짜 파티션과 함께 버려지지 않아 지난 행을 따로 지운다.
- sharding이 필요해지면 DB의 기능이 아니라 앱이나 별도 제품으로 한다.
- 이미 쌓인 데이터는 옮기지 않는다.

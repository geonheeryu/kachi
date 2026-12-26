# 063. 알림 저장소의 SQL은 jOOQ로 작성

> 미구현. 이슈 #231. 지금 동작은 docs/README-notification.md

## 배경

ADR 053은 알림 저장소를 MySQL로 옮기고, ADR 064는 JDBC로 부른다. 저장 코드의 쓰기는 거의 모두 상태를 조건으로 한 갱신이다. 앞으로 더할 관리자 조회는 상태, 채널, 수신자, 기간, 사유를 골라 붙인다.

## 결정

- notification의 세 서비스는 SQL을 jOOQ 오픈소스판으로 쓴다. 버전은 Spring Boot가 정한 3.19를 따른다.
- jOOQ 코드는 Flyway의 SQL 파일을 적용한 MySQL 컨테이너를 읽어 만들고 커밋하지 않는다.

## SQL 도구 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| jOOQ(고름) | 컬럼 이름과 타입이 스키마와 다르면 컴파일에서 드러난다. 여러 조건, 조건부 갱신, `FOR UPDATE SKIP LOCKED`([문서](https://www.jooq.org/doc/3.19/manual/sql-building/sql-statements/select-statement/for-update-clause/))를 같은 방법으로 쓴다 | 빌드에 코드 생성 단계와 의존성이 는다. 오픈소스판의 MySQL 문법은 8.0.31 기준 하나다([문서](https://www.jooq.org/javadoc/3.19.x/org.jooq/org/jooq/SQLDialect.html)) |
| Spring `JdbcClient`(반려) | Spring에 들어 있어 더할 의존성이 없다. 실행하는 SQL이 코드에 그대로 보인다 | SQL이 문자열이라 오타와 타입 오류는 실행해야 드러난다. 조건이 늘수록 문자열을 이어 붙인다 |
| JPA(반려) | user-service와 같은 방식이다. 매핑 코드가 준다 | 쓰기가 거의 모두 조건부 갱신이라 직접 쓴 쿼리로 빠진다. 그 쿼리와 영속성 컨텍스트가 어긋나지 않게 따로 관리한다 |

jOOQ의 성능은 재지 않았다. ADR 064의 수치는 `JdbcTemplate`의 것이고, jOOQ가 SQL을 만들고 결과를 옮기는 비용은 들어 있지 않다.

## 코드를 만드는 방법 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| Flyway를 적용한 MySQL 컨테이너를 읽음(고름) | 실행할 때와 같은 DB와 같은 SQL 파일에서 타입이 나온다. 파티션처럼 MySQL에만 있는 문법을 그대로 쓴다 | 새로 받은 작업 트리, CI, SQL 파일을 고친 뒤의 첫 컴파일에 Docker가 필요하다 |
| SQL 파일만 읽음(`DDLDatabase`, 반려) | Docker 없이 만든다 | SQL을 메모리의 H2에 적용해 읽어 타입이 H2를 거쳐 나온다([문서](https://www.jooq.org/doc/3.19/manual/code-generation/codegen-ddl/)). jOOQ가 읽지 못하는 문법은 주석으로 감싸 뺀다 |
| 만든 코드를 커밋함(반려) | 컴파일에 Docker가 필요 없다 | SQL 파일과 만든 코드가 어긋날 수 있다([문서](https://www.jooq.org/doc/3.19/manual/code-generation/codegen-version-control/)). 스키마를 고칠 때마다 PR에 만든 코드가 섞인다 |

## 결과

- Spring Boot가 `DSLContext`를 `TransactionAwareDataSourceProxy`에 이어 만든다([소스](https://github.com/spring-projects/spring-boot/blob/v4.0.6/module/spring-boot-jooq/src/main/java/org/springframework/boot/jooq/autoconfigure/JooqAutoConfiguration.java)). jOOQ 쿼리는 같은 스레드에서 연 Spring 트랜잭션에 든다.
- 알림 100만 건을 10분 안에 보내는지는 jOOQ를 쓴 발송 경로로 잰다.

# 055. notification-service와 worker의 DB 공유

## 배경

notification-service와 notification-worker는 따로 배포하는 프로세스이고 같은 DB `kachi_notification`을 쓴다. ADR 012는 worker를 "별도 도메인 모델을 갖는 서비스가 아니다"라고 정했지만, DB를 함께 쓰는 까닭과 나누는 때는 적지 않았다.

## 결정

두 프로세스는 DB 하나를 함께 쓴다. `notification-core`의 도메인 모델 하나를 나눠 실행하는 한 서비스로 본다. database per service 패턴이 DB를 나누는 단위는 프로세스가 아니라 서비스다([microservices.io](https://microservices.io/patterns/data/database-per-service.html)).

아래 가운데 하나가 참이 되면 DB를 나눈다.

- 다른 팀이 worker를 맡는다.
- worker가 여러 제품이 함께 쓰는 발송 서비스가 된다.

`notification-routing`은 자기 도메인 모델과 자기 DB를 갖는다. 이 결정은 routing을 바꾸지 않는다.

## 대안 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| DB 하나를 함께 씀(고름) | 접수, 발송, 복구가 알림 하나의 상태로 이어진다. 상태 변경을 한 트랜잭션에 저장한다 | 스키마를 바꾸면 둘을 함께 배포한다. 한쪽의 부하가 다른 쪽의 DB 응답에 영향을 준다 |
| 프로세스마다 DB를 둠(반려) | 따로 배포하고 따로 늘린다 | 발송 결과를 메시지로 되돌려 받아야 한다. 복구와 재발행이 worker의 상태를 바로 볼 수 없어, 그 메시지가 늦거나 사라진 경우를 따로 다뤄야 한다 |

## 결과

- 두 프로세스가 함께 쓰는 상태와 저장 형식은 `notification-core`의 도메인 모델이 정한다.
- 저장 형식을 바꾸면 두 프로세스의 코드를 함께 고치고 함께 배포한다.

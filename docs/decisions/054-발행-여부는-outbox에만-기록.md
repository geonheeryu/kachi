# 054. 발행 여부는 outbox에만 기록

## 배경

relay는 dispatch 메시지를 Kafka에 발행한 뒤 outbox와 알림을 한 트랜잭션으로 함께 고쳤다. worker는 알림이 `PUBLISHED`나 `RETRY_WAIT`일 때만 claim했다.

broker가 메시지를 받은 때부터 이 트랜잭션이 끝날 때까지 worker는 메시지를 받아도 발송하지 못한다. `DispatchNotReadyException`을 던지고 1초 뒤 다시 받는다. 재시도를 다 쓰면 메시지는 DLT로 가고, 알림은 보낼 메시지가 없는 채 `PUBLISHED`에 남는다. worker 한 대로 10.6시간 돌린 가동 측정에서 알림 대상 요약 547건 중 523건(96%)의 첫 채널 메시지가 이 재시도를 거쳤다.

이 ADR은 아래 결정을 바꾼다.

- ADR 015 "결정", "Notification": 발행 결과를 알림의 상태에도 반영하는 것
- ADR 015 "Stale PUBLISHING 회수": 회수와 늦은 결과의 확정이 알림도 함께 바꾸는 것. 회수의 기준과 outbox의 전이는 그대로다.
- ADR 050 "멈춘 알림은 notification-service가 새 dispatch로 다시 발행한다": 대상 상태에 `PUBLISHED`와 `PUBLISH_FAILED`가 있는 것. outbox 하나를 `PENDING`으로 두는 방식, `DEAD` outbox를 되살리는 것, `dispatchAttempts` 유지, 간격을 늘리는 것은 그대로다.
- ADR 050 "발행이 끝나지 않은 outbox는 알림마다 하나다": outbox의 상태로 알림의 상태를 정하는 조건과, 운영자의 outbox 복구를 `PUBLISH_FAILED`에서만 받는 것. 알림과 outbox를 한 트랜잭션에 저장하는 것은 그대로다.

ADR 012, 013, 014, 017, 024, 029에 적힌 흐름 가운데 relay가 알림을 `PUBLISHED`로 바꾸고 worker가 그 상태에서 claim하는 부분도 이 결정을 따른다. ADR 024의 "결과"에 나오는, 알림과 outbox를 한 트랜잭션에 확정하는 어댑터도 없앤다. 그 ADR들의 결정은 그대로다.

## 결정

### 발행 결과는 outbox에만 확정한다

> 미구현. 이슈 #178. 지금 동작은 docs/README-notification.md

- relay는 알림을 읽지도 쓰지도 않는다. outbox가 `PUBLISHING`이고 claim 시각과 소유자가 발행을 시작할 때와 같을 때만 그 outbox 문서 하나를 확정한다.
- 알림의 상태에서 `PUBLISHED`와 `PUBLISH_FAILED`를 없앤다. 발행했는지, 몇 번 실패했는지는 outbox를 본다.

### worker는 `REQUESTED`와 `RETRY_WAIT`에서 claim한다

> 미구현. 이슈 #178. 지금 동작은 docs/README-notification.md

메시지가 worker에 왔다는 것이 발행됐다는 사실이다. worker는 relay의 확정을 기다리지 않는다.

- 같은 메시지가 두 번 발행되어도 동시에 온 claim은 하나만 성공한다. `PROCESSING`이거나 끝난 알림은 claim되지 않는다. broker가 받은 메시지를 relay가 실패로 보고 다시 발행하는 경우도 같다.
- claim이 실패했는데 알림이 `REQUESTED`나 `RETRY_WAIT`면 중복으로 버리지 않고 다시 시도한다. 같은 알림을 두고 다른 claim과 겹친 경우다.

### 멈춘 알림의 재발행 조건

> 미구현. 이슈 #166. 지금 동작은 docs/README-notification.md

- 재발행과 기한 종료의 대상은 `REQUESTED`와 `RETRY_WAIT`에 오래 머문 알림이다. `PENDING`이나 `PUBLISHING` outbox가 있는 알림은 뺀다.
- 재발행은 `REQUESTED`를 `REQUESTED`로 되돌리기도 한다. 상태만으로는 겹친 재발행을 가를 수 없어, 저장 조건에 마지막 전이 시각을 넣는다.
- `PUBLISHED`가 아닌 outbox는 알림마다 많아야 하나다. 그 알림의 상태는 정해지지 않는다. 메시지가 broker에 닿은 뒤에는 worker가 relay보다 먼저 끝낼 수 있다.
- `DEAD` 알림의 복구는 `PENDING`이나 `PUBLISHING` outbox가 있으면 거부한다. 그 outbox가 끝난 뒤에 복구한다.
- 운영자의 outbox 복구는 알림이 `REQUESTED`나 `RETRY_WAIT`일 때만 받는다. 이미 끝난 알림의 메시지를 다시 만들지 않기 위해서다.

## 대안 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| outbox에만 적음(고름) | 한 사실을 한 곳에 적는다. relay와 worker가 같은 알림을 두고 다투지 않는다 | 알림만 봐서는 발행 전인지 후인지 모른다 |
| 둘 다 적고 worker는 `REQUESTED`에서도 claim(반려) | 관리자 조회에 발행 여부가 바로 보인다 | relay와 worker가 같은 문서를 거의 동시에 쓴다. 늦은 쪽이 트랜잭션 충돌로 실패하고, relay가 지면 그 주기의 발행이 멈춘다 |
| 둘 다 적고 재시도 간격만 줄임(반려) | 고칠 곳이 적다 | 예외가 정상 경로에 남고, 발행 표시를 기다리다 DLT로 가는 경우도 그대로다 |

outbox를 쓰는 다른 곳도 발행 여부를 outbox나 이벤트 테이블에만 적는다.

- [우아한형제들 회원시스템](https://techblog.woowahan.com/7835/): 이벤트 테이블에 발행 여부를 적는다.
- [컬리 입고 시스템](https://helloworld.kurly.com/blog/2026-outbox-pattern-and-retry-topic): outbox 레코드를 완료로 표시한다.
- [AWS 설계 가이드](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html): 발행한 outbox 행을 지운다.

## 결과

- 전과 후의 측정은 이슈 #178의 실험 단계가 남긴다.
- notification-service와 notification-worker를 함께 배포한다. 옛 worker는 `REQUESTED`를 claim하지 못하고, 새 worker는 `PUBLISHED`를 읽지 못한다.
- 접수했지만 발행하지 못한 알림은 `REQUESTED`에 머문다. 발행 실패의 횟수와 사유는 outbox에서 조회한다.
- 다른 까닭으로 DLT에 간 알림은 `REQUESTED`나 `RETRY_WAIT`에 남는다. 자동 재발행(이슈 #166)이 이 알림을 다시 보낸다.
- broker가 받은 메시지를 relay가 끝까지 실패로 보면 outbox는 `DEAD`로 남는다. 알림이 이미 끝났으면 이 outbox는 복구할 수 없고, 복구할 것도 없다.

# notification-core 리뷰 규칙

PR이 알림 접수(`RequestNotificationService`), dispatch(`DispatchNotificationService`), stale 회수(`RecoverStaleProcessingDispatchService`)를 바꾸지 않으면 이 파일은 적용하지 않는다. 괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## P0로 지적하는 것

- sent 가드(`notification:sent:{requestId}`)를 잡는 위치를 sender `send` 호출 뒤로 옮기는 것(④)
- sent 가드를 정해진 두 경우 밖에서 푸는 것. 풀어도 되는 때는 `RETRY_WAIT`를 확정한 뒤와 `send` 도중 예상하지 못한 예외로 빠져나갈 때다. `SENT`에서 푸는 것도 여기에 든다(④)
- dispatch 마커(`notification:dispatch:{notificationId}`)를 정해진 세 경우 밖에서 푸는 것. 풀어도 되는 때는 `RETRY_WAIT`를 확정한 뒤, 예상하지 못한 예외로 빠져나갈 때, claim에 실패했는데 알림이 `REQUESTED`·`PUBLISHED`·`RETRY_WAIT` 상태일 때다(②)
- 접수 중복 판정 둘(Redis 키 `notification:request:{requestId}`, Mongo unique index) 가운데 하나를 지우는 것(①)

## P1로 지적하는 것

- sent 가드를 잡은 뒤 sender `send`를 호출하기 전에 다른 I/O를 넣는 것. 그 사이에 프로세스가 죽으면 알림이 유실된다(`docs/알림-멱등-가드.md` 가드 ④의 창)

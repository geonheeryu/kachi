# notification-core 리뷰 지시

알림 접수(`RequestNotificationService`), dispatch(`DispatchNotificationService`), stale 회수(`RecoverStaleProcessingDispatchService`)를 바꾸지 않는 PR이면 건너뛴다. 가드 번호는 `docs/알림-멱등-가드.md`의 층 번호다.

## P0로 내는 것

- sent 가드(`notification:sent:{requestId}`)를 잡는 위치를 sender `send` 호출 뒤로 옮기는 것(④)
- sent 가드를 `RETRY_WAIT` 확정 뒤, `send` 도중 예상 밖 예외로 빠져나갈 때 말고 다른 때 푸는 것. `SENT`에서 푸는 것이 여기에 든다(④)
- dispatch 마커(`notification:dispatch:{notificationId}`)를 `RETRY_WAIT` 확정 뒤, 예상 밖 예외로 빠져나갈 때, claim에 실패했는데 알림이 `REQUESTED`·`PUBLISHED`·`RETRY_WAIT`일 때 말고 다른 때 푸는 것(②)
- 접수 중복 판정(Redis 키 `notification:request:{requestId}`와 Mongo unique index) 가운데 하나를 지우는 것(①)

## P1로 내는 것

- sent 가드 선점과 sender `send` 호출 사이에 다른 I/O를 넣는 것(`docs/알림-멱등-가드.md` 가드 ④의 창)

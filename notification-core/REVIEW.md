# notification-core 리뷰 규칙

이 파일은 PR이 알림 접수(`RequestNotificationService`), dispatch(`DispatchNotificationService`), stale 회수(`RecoverStaleProcessingDispatchService`), DEAD 복구(`NotificationAdminService`) 가운데 하나라도 바꿨을 때 적용한다. 괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## P0으로 지적하는 것

- sent 가드(`notification:sent:{requestId}`)를 잡는 위치를 sender `send` 호출 뒤로 옮기는 것(④)
- sent 가드를 다음 두 경우가 아닌데 푸는 것(④). 두 경우는 dispatch가 sender의 재시도 가능 실패로 `RETRY_WAIT`를 확정한 뒤와 `send` 도중 예상하지 못한 예외로 빠져나갈 때다. `SENT`를 확정한 뒤, stale 회수, DEAD 복구에서 푸는 것도 여기에 든다
- dispatch dedupe 키(`notification:dispatch:{notificationId}`)를 다음 세 경우가 아닌데 푸는 것(②). 세 경우는 `RETRY_WAIT`를 확정한 뒤, 예상하지 못한 예외로 빠져나갈 때, claim에 실패했는데 알림이 `REQUESTED`·`PUBLISHED`·`RETRY_WAIT` 상태여서 다시 소비해야 할 때다

## P1로 지적하는 것

- sent 가드를 잡은 뒤 sender `send`를 호출하기 전에 다른 I/O를 넣는 것. 그 사이에 프로세스가 죽으면 알림이 유실된다(`docs/알림-멱등-가드.md` 가드 ④의 창)

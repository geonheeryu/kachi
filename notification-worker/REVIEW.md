# notification-worker 리뷰 규칙

이 파일은 PR이 sender(`adapter/outbound/sender/`)나 vendor idempotency key 어댑터(`RedisNotificationIdempotencyKeyAdapter`)를 바꿨을 때 적용한다. 괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## P0으로 지적하는 것

- vendor idempotency key를 재시도마다 새로 만드는 것. 키는 notificationId당 하나다(③)

## 질문으로 올리는 것

- 새 sender를 더하면서 그 vendor API가 idempotency key를 지원하는지, 지원한다면 `SendNotificationCommand.idempotencyKey`를 넘기는지 PR에서 알 수 없는 것(③)

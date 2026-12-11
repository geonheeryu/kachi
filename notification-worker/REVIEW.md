# notification-worker 리뷰 규칙

PR이 sender(`adapter/outbound/sender/`)와 vendor idempotency key(`RedisNotificationIdempotencyKeyAdapter`)를 바꾸지 않으면 이 파일은 적용하지 않는다. 괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## P0로 지적하는 것

- vendor idempotency key를 재시도마다 새로 만드는 것. 키는 notificationId당 하나다(③)

## P1로 지적하는 것

- vendor API가 idempotency key를 받는데, 그 sender가 `SendNotificationCommand.idempotencyKey`를 넘기지 않는 것(③)

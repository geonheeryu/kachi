# notification-worker 리뷰 지시

sender(`adapter/outbound/sender/`)와 vendor idempotency key(`RedisNotificationIdempotencyKeyAdapter`)를 바꾸지 않는 PR이면 건너뛴다. 가드 번호는 `docs/알림-멱등-가드.md`의 층 번호다.

## P0로 내는 것

- vendor idempotency key를 재시도마다 새로 만드는 것. 키는 notificationId당 하나다(③)

## P1로 내는 것

- 키를 받는 vendor API의 sender가 `SendNotificationCommand.idempotencyKey`를 vendor에 넘기지 않는 것(③)

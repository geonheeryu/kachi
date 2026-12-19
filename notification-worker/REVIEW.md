# notification-worker 리뷰 규칙

괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## 질문으로 올리는 것

- **vendor 키 지원**: 새 sender를 더하면서 그 vendor API가 idempotency key를 받는지, 받는다면 `SendNotificationCommand.idempotencyKey`를 넘기는지 PR에서 알 수 없는 것(③)

# notification-worker 리뷰 규칙

이 파일은 PR이 sender(`adapter/outbound/sender/`), vendor idempotency key 어댑터(`RedisNotificationIdempotencyKeyAdapter`), dispatch dedupe 어댑터(`RedisNotificationDeduplicationAdapter`) 가운데 하나라도 바꿨을 때 적용한다. 괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

관련 결정: ADR 028(발송 직전 주소 조회와 스킵).

## P0으로 지적하는 것

- vendor idempotency key를 재시도마다 새로 만드는 것. 키는 notificationId당 하나다(③)

## P1로 지적하는 것

- 수신 주소가 로그, failure message, 저장소에 닿는 새 자리에 `// ADDRESS-EXPOSURE` 마커가 없는 것. 마커를 다는 규칙은 ADR 028의 주소 캐시 결정에 있다

## 질문으로 올리는 것

- 새 sender를 더하면서 그 vendor가 idempotency key를 받는지, 받는다면 `SendNotificationCommand.idempotencyKey`를 넘기는지 PR에서 알 수 없는 것(③)

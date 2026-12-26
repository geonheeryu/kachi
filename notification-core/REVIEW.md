# notification-core 리뷰 규칙

괄호 안의 번호는 `docs/알림-멱등-가드.md`의 가드 층 번호다.

## P0으로 지적하는 것

- **sent 가드 위치**: sent 가드(④, `notification:sent:{requestId}`)를 잡는 위치를 sender `send` 호출 뒤로 옮기는 것
- **sent 가드 해제**: sender의 재시도 가능 실패로 `RETRY_WAIT`를 확정한 뒤가 아닌데 ④를 푸는 것
  - 예: `SENT`나 `OUTCOME_UNKNOWN`을 확정한 뒤, sender가 분류하지 못한 예외를 던졌을 때, stale 회수, DEAD 복구에서 ④를 푸는 것

## P1로 지적하는 것

- **sent 가드 창**: ④를 잡은 뒤 sender `send`를 부르기 전에 다른 I/O를 넣는 것. 그 사이에 프로세스가 죽으면 알림이 유실된다(`docs/알림-멱등-가드.md` 가드 ④의 창)

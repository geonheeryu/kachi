# PR 검토 결함 이력

경로별로 과거에 결함이 났거나 결정 문서가 결함 조건을 적어 둔 자리와, 그 결함이 다시 생기는지 확인하는 방법이다. 2단 검토 봇은 PR 경로와 글롭이 맞는 줄만 시스템 프롬프트로 받고, `pr-defect-reviewer`는 변경 파일과 글롭이 맞는 줄을 읽는다. 결정은 `docs/decisions/041-pr-위험-등급과-레이블.md`에 있다.

이 줄은 같은 결함이 다시 생기는지 볼 관점이다. 지적은 여전히 결함이 생기는 입력이나 순서를 적을 수 있을 때만 낸다.

한 줄은 `- `로 시작하고 칸 넷(경로 글롭, 결함이 생기는 입력이나 순서, 확인 방법, 출처)을 가운뎃점 앞뒤 공백으로 나눈다. 스크립트가 네 칸으로 읽으므로 칸 안에는 가운뎃점 구분자를 쓰지 않는다. 출처는 `PR #번호 지적 번호`, `ADR 번호 절`, `docs/` 경로 가운데 하나로 시작한다.

근거가 문서의 절이면 `.agents/code-review-guideline.md`에 두고, 근거가 과거 지적이나 장애면 이 파일에 둔다. 갱신은 `python3 scripts/harness/pr_review_ledger.py candidates --repo <owner/repo>`가 낸 후보에서 사람이 골라 확인 방법을 채우고 PR로 반영한다.

## 이력

- `ai-service/src/main/**/outbox/**` · 발행 결과 반영 CAS의 `claimedAt`을 relay가 자기 시계로 다시 만들면 MongoDB가 밀리초로 잘라 저장한 값과 달라 조건이 영원히 맞지 않는다 · finalize가 claim이 돌려준 `claimedAt`을 그대로 기대값으로 쓰는지 본다 · ADR 022 저장 경계
- `ai-service/src/main/**/application/service/**` · 요약 버전 insert, story CAS, outbox insert가 한 Mongo transaction이 아니면 발행은 됐는데 저장이 실패해 없는 요약의 알림이 나가거나, 저장 뒤 발행이 빠진다 · outbox insert가 요약 저장과 같은 transaction 안에 있는지 본다 · ADR 022 저장 경계
- `notification-*/src/main/**/outbox/**` · 늦은 publish 결과를 `_id + PUBLISHING + claim` 조건 없이 덮어쓰면 다른 claim이 확정한 outbox가 되돌아간다 · finalize 저장이 전이 전 인스턴스의 claim 값을 조건으로 쓰는 CAS인지 본다 · ADR 024 결정 2
- `notification-core/src/main/**/application/service/*Dispatch*.kt` · 가변 전이 뒤의 인스턴스에서 `claimedAt`·`claimedBy`를 읽어 CAS 기대값으로 쓰면 값이 지워져 확정이 늘 어긋난다 · CAS 기대값을 전이 전 인스턴스에서 읽는지 본다 · ADR 024 배경
- `notification-routing/src/main/**/RouteNotificationService.kt` · 페이지의 broker ack를 모두 받기 전에 커서를 저장하면 실패한 페이지의 요청이 재전달에서 다시 발행되지 않고 빠진다 · 커서 저장(`advance`, `complete`)이 페이지 발행의 ack 대기 뒤에 있는지 본다 · ADR 035 수신자는 페이지로 읽고, 페이지마다 진행 커서를 저장한다
- `notification-routing/src/main/**` · `RoutingJob`의 `advance`·`complete` 저장이 `status = STARTED`와 전이 전 `cursor` 조건 없이 덮어쓰면 두 인스턴스가 같은 job을 처리할 때 커서가 뒤로 가거나 COMPLETED가 STARTED로 되돌아간다 · 저장이 조건부 갱신이고 불일치에서 예외를 올리는지 본다 · ADR 035 수신자는 페이지로 읽고, 페이지마다 진행 커서를 저장한다
- `notification-*/src/main/**/*Dispatch*.kt` · vendor 호출이 200을 받은 뒤 결과 저장 전에 worker가 죽으면 stale 회수 뒤 다른 worker가 같은 알림을 한 번 더 보낸다 · sent 가드(`notification:sent:{requestId}`)를 `send` 직전에 잡고 `SENT`에서 풀지 않는지 본다 · docs/알림-멱등-가드.md 층별로 보는 이유, 가드 ④의 창, 언제 풀리는가
- `notification-*/src/main/**/*Dispatch*.kt` · Kafka 재전달이나 리밸런스로 같은 dispatch 메시지를 두 worker가 쥐면 동시에 발송한다 · dispatch dedupe 마커(`notification:dispatch:{notificationId}`)를 claim 전에 잡고, 문서의 세 시점(`RETRY_WAIT` 확정 뒤, 예상 밖 예외, 다시 소비해야 하는 claim 실패) 밖에서 풀지 않는지 본다 · docs/알림-멱등-가드.md 층별로 보는 이유, 언제 풀리는가

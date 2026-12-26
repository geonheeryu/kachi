# 리뷰 규칙

kachi에서 가장 비싼 실수는 둘이다. 알림이 한 수신자에게 두 번 가거나 다른 수신자에게 가거나 조용히 사라지는 것, 그리고 실제 비밀 값이 공개 저장소에 들어가는 것이다. 가드 ④의 창처럼 원문 문서가 중복과 유실 가운데 하나를 고른 곳에서는 그 선택을 따른다(`docs/알림-멱등-가드.md` 가드 ④의 창).

이 파일과 하위 디렉터리의 `REVIEW.md` 항목으로 지적할 때는 `<파일 경로>: <항목 이름>`을 인용한다. 한 변경이 여러 등급의 항목에 걸리면 높은 등급으로 낸다.

## P0으로 지적하는 것

- **중복 발송**: 같은 알림이 한 수신자에게 두 번 나갈 수 있는 변경. 다음이 여기에 든다
  - 멱등 가드 네 층(`docs/알림-멱등-가드.md`) 가운데 하나를 지우는 것. ①은 Redis 키 `notification:request:{requestId}`와 Mongo unique index `ux_notifications_request_id` 둘이다
  - 층마다 키를 만드는 식별자를 바꾸는 것. ①·④는 `requestId`, ②·③은 `notificationId`다. ④의 키에 claim을 더하면서 stale 회수도 같은 키를 잡게 하는 것(ADR 062)은 들지 않는다
  - routing의 `requestId`(`RoutingRequestId`)와 `eventKey`(`RoutingEventKey`)의 구성 요소를 바꾸는 것. 두 키는 이벤트와 수신자, 채널만으로 정해진다(ADR 035 멱등 키). 같은 알림이 다른 키를 받으면 중복 발송이 되고, 다른 알림이 같은 키를 받으면 유실된다
  - ④의 TTL(`kachi.notification.dispatch.idempotency-key-ttl`, 24h)을 줄이거나 ④에 그보다 짧은 TTL(예: `dedupe-ttl`)을 쓰는 것
- **오발송**: 요청의 `recipientId`·`channel`과 다른 수신자나 채널로, 또는 그 둘로 조회하지 않은 주소로 알림이 나갈 수 있는 변경
- **성공 전 확정**: 성공을 뜻하는 상태(outbox `PUBLISHED`, 알림 `SENT`)나 발행 완료를 전제로 한 진행 표시(routing 커서)를, 성공을 확인하기 전에 저장하거나 성공이 아닌 결과를 받고 저장하는 것. sent 가드를 잡는 위치는 `notification-core/REVIEW.md`가 다룬다
  - 예: broker ack 전에 outbox 행을 `PUBLISHED`로 바꾸는 것, ack를 모두 받기 전에 routing 커서를 저장하는 것, sender가 `Success`를 돌려주기 전에 알림을 `SENT`로 저장하는 것
- **outbox 분리**: 도메인 변경과 그 변경을 알리는 outbox 행을 서로 다른 트랜잭션에서 저장하는 것
  - 예: 알림 접수와 dispatch outbox, 요약 버전과 ai-service outbox
- **결과 확정 CAS**: claim으로 소유권을 잡는 aggregate(알림, outbox)에서, 외부 side effect 뒤의 결과 확정을 전이 전 인스턴스의 claim을 기대값으로 하는 저장소 CAS 말고 다른 방식으로 하는 것. 무조건 저장하는 것과 전이 전에 따로 떠 둔 값을 기대값으로 쓰는 것이 여기에 든다(`docs/개발가이드.md` 도메인 모델 관례)
- **비밀 값**: 실제 비밀 값(토큰, 비밀번호, 개인 키, 설정에 넣는 webhook 주소)을 코드, 커밋되는 설정, 문서에 넣거나 로그에 남기는 것. 프로파일과 무관하게 설정의 기본값(`${VAR:값}`)도 여기에 든다. 테스트 소스셋(`src/test` 등)에서 테스트용으로 만든 값은 해당하지 않는다
  - 사용자 채널 바인딩의 주소(webhook 주소 포함)는 이 항목이 아니라 "채널 주소 노출"을 따른다
- **역할 분기**: 발송 경로(notification-routing, notification-service, notification-core, notification-worker)에서 받을 사람이 정해진 뒤 특정 `recipientId` 값이나 역할(관리자 등)에 따라 처리를 나누는 것. 발송 경로의 입력은 수신자, 채널, 주소, 내용뿐이다(`AGENTS.md` 구조 규칙)
  - routing이 이벤트 종류로 받을 사람을 고르는 단계(격리 알림의 `findAdmins`, ADR 025)와 알림 식별자로 하는 멱등·상태 처리는 해당하지 않는다

## P1로 지적하는 것

- **수신자 용어**: 발송 경로와 `notification-contract`에 새로 선언하는 필드, 변수, 파라미터 이름이 수신자를 `recipientId`, `channel`, `address` 밖의 말(합성어, 리터럴 `admin`)로 부르는 것(`AGENTS.md` 구조 규칙). 이미 있는 이름(`userId`, `findAdmins` 등)이 바뀐 줄에 들어간 것과 vendor API 클라이언트의 인자 이름(`webhookUrl`, `chatId`)은 해당하지 않는다
- **vendor 키 재생성**: vendor idempotency key(`docs/알림-멱등-가드.md`의 ③)를 재시도마다 새로 만드는 것. 키는 `notificationId`당 하나다
- **계약 짝 맞춤**: `*-contract` 모듈 필드의 이름이나 의미를 바꾸면서, 그 계약의 생산자나 소비자 가운데 하나라도 같은 PR에서 맞추지 않은 것. 옛 메시지와의 호환이 없다는 것은 지적하지 않는다
- **채널 주소 노출**: 채널 주소 원문이 남는 코드를 새로 넣는 것
  - user-service: 채널 주소 원문(`ChannelAddress.value`)을 로그에 넣는 것(`docs/도메인모델-user.md` 채널 주소)
  - notification 모듈: 채널 주소가 Kafka 메시지, 로그, 실패 사유(`failureReason`), Mongo 문서에 남는 것(ADR 025, ADR 028). worker의 Redis 주소 캐시는 ADR 028이 정한 작업 기억이라 해당하지 않는다. 그 자리(윗줄 주석이나 KDoc)에 `ADDRESS-EXPOSURE` 마커를 단 것은 P1이 아니라 질문으로 낸다
- **테스트 무력화**: 테스트나 테스트 빌드 설정에 고정 시간 대기(`Thread.sleep`, `delay`), 실패 시 재실행, 건너뛰기(`@Disabled`, 새 `assumeTrue`)를 넣는 것(`docs/테스트전략.md` flaky 테스트). deadline이 있는 루프에서 조건을 확인하며 기다리는 대기(e2e-test `NotificationStore.awaitStatus`의 모양)는 해당하지 않는다

## 지적하지 않는 것

- **CI가 잡는 것**: 컴파일 오류와 테스트 실패. push 전의 `verify.fast`와 CI의 `test`·`e2e`가 잡는다. `src/realTest`는 CI가 컴파일하지 않으므로 그 컴파일 오류는 지적한다
- **ArchUnit이 잡는 것**: 아키텍처 테스트(ArchUnit)가 검사하는 계층 의존 방향과 패키지 배치
- **하위 호환과 이행**: 하위 호환이나 데이터 이행이 없다는 것. 이 저장소는 저장된 데이터를 지우고 다시 만든다
  - 예: 호환 필드 없이 필드를 지우거나 이름을 바꾼 것, 이행 스크립트 없이 스키마를 바꾼 것, 옛 형식 문서를 읽는 분기가 없는 것
- **어댑터 재시도**: outbox, Kafka offset, 주기 실행이 다시 부르는 경로의 외부 호출에 재시도가 없다는 것. 어댑터는 한 번 호출하고 실패를 분류하기만 한다
- **실수 방지 장치 우회**: 실수 방지 장치가 잡지 못하도록 바꿔 쓴 명령, 파일 경로, 리뷰 기록. 이 장치는 작성 세션의 실수를 막을 뿐 권한 경계가 아니다. 권한 경계는 GitHub이 강제하는 워크플로 `permissions`와 `main` ruleset, 워크플로가 `main`에서 꺼내 쓰는 지침과 스크립트다
  - 장치: 로컬 훅(`scripts/harness/hooks/`)의 정규식, PR 등급 규칙(`.agents/pr-risk-rules.json`, `scripts/harness/pr_risk.py`)의 glob, push gate(`scripts/harness/githooks/pre-push`의 `git notes --ref=kachi-review` 확인), 2단 요약의 `1단 미확인 커밋` 대조
  - 예: 따옴표나 heredoc 안에 넣은 명령, `bash -c`나 스크립트 파일로 감싼 명령, 하위 명령 앞에 옵션이나 환경 변수를 둔 명령, 옵션 순서를 바꾼 명령, 규칙의 glob 밖으로 옮긴 파일
  - PR이 장치를 고쳐, 전에 막거나 높은 등급으로 매기던 명령이나 경로를 응답 없이 통과시키거나 낮은 등급으로 매기게 된 것은 지적한다
  - CI 스크립트가 PR 내용, 모델 출력, 다른 계정의 코멘트, API 응답, fork PR의 파일 이름을 다루는 코드는 이 항목에 들지 않는다. 이 입력은 작성 세션 밖에서 온다

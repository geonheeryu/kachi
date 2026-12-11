# 리뷰 규칙

결함 리뷰어와 검토 봇은 `.agents/pr-review-common.md` 다음에, 지침 리뷰어는 `.agents/code-review-guideline.md`와 함께 이 파일을 읽는다. 지침과 에이전트 정의는 이 파일과 하위 디렉터리의 `REVIEW.md`를 저장소 지시라고 부른다. 하위 디렉터리의 `REVIEW.md`는 PR이 그 디렉터리 아래 파일을 바꿨을 때 함께 읽는다. 이 파일의 규칙을 근거로 지적할 때는 파일 경로, 절 제목, 해당 항목을 함께 인용한다. 한 변경이 여러 등급의 항목에 걸리면 높은 등급으로 낸다.

관련 결정: ADR 013(notification 요청 접수와 dispatch 발행 흐름), 015(notification outbox 발행 보장과 recovery 정책), 022(ai-service outbox와 이벤트 발행 보장), 025(키워드 구독과 알림 라우팅), 026(키워드 identity와 구독, 채널 바인딩), 028(발송 직전 주소 조회와 스킵), 035(notification-routing의 story 요약 소비와 storyId 멱등), 037(코드 리뷰 2단 구성), 042(리뷰봇 실무 구성).

## P0으로 지적하는 것

- 같은 알림이 한 수신자에게 두 번 나갈 수 있는 변경. 멱등 가드 네 층(`docs/알림-멱등-가드.md`) 가운데 하나를 지우는 것과 층마다 키를 만드는 식별자(①·④ `requestId`, ②·③ `notificationId`)를 바꾸는 것, ④의 TTL(`idempotency-key-ttl`, 24h)을 줄이는 것이 여기에 든다. ①은 Redis 키와 Mongo unique index(`ux_notifications_request_id`) 둘이다
- 요청과 다른 수신자, 채널, 주소로 알림이 나갈 수 있는 변경
- 도메인 변경과 그 변경을 알리는 outbox 행을 서로 다른 트랜잭션에서 저장하는 것
  - 예: 알림 접수와 dispatch outbox, 요약 버전과 ai-service outbox
  - outbox 행이 알리지 않는 저장(ai-service의 `AiRun`)은 해당하지 않는다
- 발행에 성공하지 않은 outbox 행을 `PUBLISHED`로 바꾸는 것
- 발행 완료를 전제로 한 상태를 broker ack를 받기 전에 저장해, 발행이 실패하면 알림이 유실되는 것
  - 예: ack를 모두 받기 전에 routing 커서를 저장하는 것
- sender가 `Success`를 돌려주기 전에 `SENT`를 저장하거나, `Success`가 아닌 결과로 `SENT`를 저장하는 것. sent 가드를 잡는 위치는 `notification-core/REVIEW.md`가 다룬다
- 실제 비밀 값(토큰, 비밀번호, 개인 키, 설정에 넣는 webhook 주소)을 코드, 커밋되는 설정, 문서에 넣거나 로그에 남기는 것. 테스트용으로 만든 값은 해당하지 않는다
  - 사용자 채널 바인딩의 주소(webhook 주소 포함)는 채널 주소로 보고 아래 P1의 채널 주소 항목을 따른다
- 발송 경로(routing, notification-service, notification-core, notification-worker)에서 받을 사람을 고른 뒤 수신자의 정체나 역할(특정 `recipientId` 값, 관리자 등)에 따라 처리를 나누는 것. 발송 경로의 입력은 수신자, 채널, 주소, 내용뿐이다(`AGENTS.md` 구조 규칙)
  - routing이 받을 사람을 고르는 단계(격리 알림의 `findAdmins`)와 알림 식별자로 하는 멱등·상태 처리는 해당하지 않는다

## P1로 지적하는 것

- 새로 만드는 식별자에서 수신자를 나타내는 이름에 `recipientId`, `channel`, `address` 외의 말(합성어, 리터럴 `admin`)을 쓰는 것. 이미 있는 이름(`userId`, `findAdmins`, `adminAddresses` 등)이 바뀐 줄에 들어간 것은 해당하지 않는다
- `*-contract` 모듈 필드의 이름이나 의미를 바꾸면서, 그 계약의 생산자나 소비자 가운데 하나라도 같은 PR에서 맞추지 않은 것. 옛 메시지와의 호환이 없다는 것은 지적하지 않는다
- user-service에서 채널 주소 원문(`ChannelAddress.value`)을 로그에 넣는 것(`docs/도메인모델-user.md` 채널 주소)
- notification 모듈(routing, service, core, worker)에서 채널 주소가 로그, 실패 사유(`failureReason`), 저장소에 남는 코드를 새로 만들면서 `// ADDRESS-EXPOSURE` 마커를 달지 않은 것. 마커를 다는 규칙은 ADR 028의 주소 캐시 결정에 있다
- 테스트에 고정 시간 대기(`Thread.sleep`, `delay`), 실패 시 재실행, 건너뛰기(`@Disabled`, 새 `assumeTrue`)를 넣는 것(`docs/테스트전략.md` flaky 테스트). deadline이 있는 루프에서 조건을 확인하며 기다리는 대기(e2e-test `NotificationStore.awaitStatus`의 모양)는 해당하지 않는다

## 지적하지 않는 것

- 컴파일 오류와 테스트 실패. 리뷰 전의 `verify.fast`와 CI의 `test`·`e2e`가 잡는다. `src/realTest`는 CI가 컴파일하지 않으므로 그 컴파일 오류는 지적한다
- 계층 의존 방향과 패키지 배치. 아키텍처 테스트(ArchUnit)가 검사한다
- 하위 호환이나 데이터 이행이 없다는 것. 이 저장소는 저장된 데이터를 지우고 다시 만든다
  - 예: 호환 필드 없이 필드를 지우거나 이름을 바꾼 것, 이행 스크립트 없이 스키마를 바꾼 것, 옛 형식 문서를 읽는 분기가 없는 것
- 외부 호출에 재시도가 없다는 것. 어댑터는 한 번 호출하고 실패를 분류하기만 한다. 재시도는 outbox, Kafka offset, 주기 실행이 맡는다
- 결함 리뷰어와 검토 봇은 마크다운 문서의 내용과 문체를 지적하지 않는다. 지침 리뷰어가 본다
- 실수 방지 장치가 잡지 못하도록 바꿔 쓴 명령, 파일 경로, 리뷰 기록. 이 장치는 작성 세션의 실수를 막을 뿐 권한 경계가 아니다. 권한 경계는 GitHub이 강제하는 워크플로 `permissions`와 `main` ruleset, 워크플로가 PR의 base 커밋에서 꺼내 쓰는 지침과 스크립트다
  - 장치: 로컬 훅(`scripts/harness/hooks/`)의 정규식, PR 등급 규칙(`.agents/pr-risk-rules.json`, `scripts/harness/pr_risk.py`)의 glob, push gate(`scripts/harness/githooks/`, `git notes --ref=kachi-review`, 미구현), 2단 요약의 `1단 미확인 커밋` 대조(미구현)
  - 예: 따옴표나 heredoc 안에 넣은 명령, `bash -c`나 스크립트 파일로 감싼 명령, 하위 명령 앞에 옵션이나 환경 변수를 둔 명령, 옵션 순서를 바꾼 명령, 규칙의 glob 밖으로 옮긴 파일
  - 이 항목에서 빠져 지적하는 것: PR이 장치를 고쳐, 전에 막거나 높은 등급으로 매기던 명령이나 경로를 그냥 통과시키거나 낮은 등급으로 매기게 된 것
  - 이 항목에서 빠져 지적하는 것: CI 스크립트가 PR 내용, 모델 출력, 다른 계정의 코멘트, API 응답, fork PR의 파일 이름을 다루는 코드. 이 입력은 작성 세션 밖에서 온다

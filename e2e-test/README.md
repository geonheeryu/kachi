# e2e-test

서비스 여덟 개의 bootJar를 컨테이너로 실행해 기사 수집, story 조립, 요약, 라우팅, 발송 사이클을 끝까지 확인하는 모듈이다. 외부 vendor인 Google News RSS, Google OAuth2, LLM, TEI 추론 서버 둘은 테스트 JVM 안의 stub이 받고, 발송 vendor는 worker의 mock sender다. 다른 모듈은 이 모듈에 의존하지 않고, 이 모듈은 각 서비스의 bootJar, 계약 모듈, `web` 모듈의 화면 시험(`web/cycle/`)만 사용한다.

## 실행

```sh
./gradlew :e2e-test:e2eTest
```

`./gradlew test`와 `check`에 포함되지 않는다. Docker Desktop과 `DOCKER_HOST`가 필요하며 조건은 `docs/user-intervention.md` 2번에 있다. Node.js와 Google Chrome도 필요하다(같은 문서 10번). 테스트 분류와 정책은 `docs/테스트전략.md`에 있다.

통과 여부는 `build/test-results/e2eTest/`의 XML로 본다. 테스트가 실패하면 서비스 컨테이너마다 로그 끝 120줄이 그 테스트의 `system-out`에 남는다.

## 구성

- `KachiCycleE2ETestBase`: 공유 클러스터 연결, 기사 게시, 수집 API 호출, story와 요약 레코드 대기, 관리자 알림 확인.
- `StorySummaryNotificationE2ETest`: 3채널 발송, 수신자당 한 통, 요약 이벤트 재전달 멱등, 바인딩 없는 수신자 스킵.
- `StorySplitE2ETest`: 다른 사건으로 판정된 기사의 분리와 거절, 그 뒤의 요약과 발송.
- `StoryArticleExclusionNotificationE2ETest`: LLM이 받지 않는 기사를 뺀 요약과 관리자 알림.
- `StoryQuarantineNotificationE2ETest`: story 격리 알림의 관리자 채널 발송.
- `OAuthLoginE2ETest`: 브라우저가 gateway로 하는 가입과 로그인, 채널 연결과 키워드 등록, 토큰 재발급, 로그아웃.
- `BrowserCycleE2ETest`: 설치된 Chrome으로 가입해 채널과 키워드를 등록하고, 그 키워드의 요약을 화면에서 읽는 전체 흐름. 화면을 조작하는 시험 파일은 `web/cycle/`에 있다.
- `ServiceTokenE2ETest`: 서비스 토큰이 없거나 허락되지 않은 호출의 거부.
- `AdminApiAuthenticationE2ETest`: 관리자 토큰이 없는 운영 API 호출의 거부.
- `NotificationResendE2ETest`: 도착한 알림의 운영자 재발송과, 이미 다시 보낸 횟수를 보지 못한 요청의 거부. 여러 건 재발송의 접수와 조작 기록, 같은 수신자에게 띄운 발행 시각.
- `NotificationSearchE2ETest`: 접수한 알림을 조건과 요청 식별자로 찾는 관리자 검색.
- `NotificationDltOutboxSearchE2ETest`: 발송 DLT의 메시지와 알림 outbox를 상태와 기간으로 찾는 관리자 검색.
- `NotificationDatabaseE2ETest`: 알림용 MySQL 데이터베이스 둘과 서비스 계정 셋의 권한.
- `RedisAccountE2ETest`: 서비스마다의 Redis 계정이 자기 key만 읽고 쓰는지.
- `support/KachiCluster`, `KachiInfrastructure`, `KachiServiceContainer`: 인프라 컨테이너(MySQL, Redis, MongoDB, Kafka, Qdrant)와 서비스 컨테이너. 클러스터는 JVM 하나에 한 번 뜨고 모든 테스트 클래스가 공유한다.
- `support/TestGoogleNewsServer`, `TestGoogleOAuthServer`, `TestLlmServer`, `TestTeiServer`, `TestStubServer`: 외부 vendor stub. LLM과 TEI의 실제 호출은 ai-service와 story-service의 `realTest`에서 검증한다.
- `support/StoryMarker`, `TestKeyword`: 테스트마다 새로 만드는 story 표지와 키워드.
- `support/NotificationStore`, `PrometheusMetrics`, `UserServiceClient`, `WebBrowser`, `OAuthLoginBrowser`, `BrowserHttp`, `KafkaSupport`, `JsonHttp`, `ServiceLogsOnFailure`: 단언과 호출 도우미.

## 사용자 가입과 로그인

모든 시나리오의 사용자는 Google OAuth2 stub으로 로그인해 가입한다. 브라우저의 요청을 일으키는 시나리오는 gateway에 접속한다. `BrowserCycleE2ETest`는 설치된 Chrome으로 로그인하고, `OAuthLoginE2ETest`, `ReceivedNotificationE2ETest`, `DashboardE2ETest`는 `WebBrowser`가 세션 쿠키와 CSRF token으로 요청한다.

사용자로 부르는 그 밖의 요청은 user-service가 발급한 access token을 쓴다. `OAuthLoginBrowser`가 gateway의 역할도 해, 브라우저 난수의 해시를 콜백에 싣고 받은 로그인 코드를 토큰으로 바꾼다. 토큰의 서명, claim, 발급 순서가 바뀌어도 테스트가 따로 흉내 낼 것이 없다.

- 반려한 안: user-service에 넘긴 키로 테스트가 access token을 만든다. 로그인을 거치지 않아 빠르지만, 토큰의 모양이 바뀔 때마다 테스트도 고쳐야 하고 로그인이 깨져도 드러나지 않는다.
- 반려한 안: 테스트용 로그인 API를 user-service에 둔다. 토큰을 쉽게 받지만, 인증을 건너뛰는 경로가 배포하는 코드에 들어간다.

## 테스트 격리

테스트는 고유 키워드와 story 표지(`e2e-story-` 뒤에 16진수 12자)를 만들고, 표지를 기사 제목에 넣는다. stub은 요청에 든 표지로 응답을 정한다.

- TEI 임베딩 stub은 표지에서 정한 단위 벡터에 텍스트마다 다른 성분을 가중치 0.2로 더해 정규화한다.
  - 같은 표지의 기사끼리는 코사인이 약 0.96이라 story-service 기본값 `theta-high` 0.70을 넘어 한 story에 붙는다.
  - 표지 뒤에 `-branch`가 붙은 기사는 그 표지의 나머지 기사와 코사인이 약 0.65다. 판정기를 거쳐 같은 story에 붙고, 분리를 요청하면 `theta-high`보다 낮아 나뉜다.
  - 표지가 다른 기사와는 코사인이 0 근처라 `theta-low` 0.60에 닿지 않고 새 story가 된다.
- TEI judge stub의 rerank 점수는 질의와 후보의 표지가 같으면 0.95, 다르면 0.05다.
- LLM stub은 요청 본문의 표지에 정해 둔 응답을 돌려준다. 거절하기로 한 기사의 제목이 본문에 있으면 표지와 무관하게 400이다.

## 덮어쓰는 설정

서비스는 `local` 프로파일로 뜨고, 인프라·stub·user-service·notification-service 주소, 브라우저가 접속할 gateway의 주소, 비밀번호와 키, 아래 값을 환경변수로 덮는다.

| 서비스 | 환경변수 | 값 | 이유 |
| --- | --- | --- | --- |
| gateway | `MANAGEMENT_SERVER_ADDRESS` | `0.0.0.0` | gateway 컨테이너 밖에서 테스트 JVM이 health를, Prometheus가 지표를 읽는다. |
| collector-service | `KACHI_COLLECTOR_PROVIDERS_NAVER_ENABLED`, `..._FINNHUB_ENABLED` | `false` | credential이 없으면 기동에 실패하는 provider다. |
| collector-service | `KACHI_COLLECTOR_SCHEDULER_NEWS_ENABLED` | `false` | 수집은 테스트가 운영 API로 일으킨다. 스케줄러 실행과 겹치면 API가 409를 돌려준다. |
| collector, story, ai | `KACHI_*_OUTBOX_RELAY_INITIALDELAY`, `..._FIXEDDELAY` | `1s` | 기본값은 15s와 5s다. |
| ai-service | `KACHI_AI_SCHEDULER_KEYWORDEXPANSION_ENABLED` | `false` | 시나리오 밖에서 LLM stub을 부르는 주기 작업이다. |
| ai-service | `KACHI_AI_STORYSUMMARY_MININTERVAL` | `1s` | 같은 story의 다음 요약까지 두는 간격이다. 기본값은 30m이다. |
| ai-service | `KACHI_AI_STORYSUMMARY_EXCLUSION_MAXPERROUND` | `1` | 한 라운드의 제외 상한이다. 기본값은 3이고, 격리 시나리오가 기사 셋으로 상한에 닿게 한다. |
| notification-worker | `KACHI_NOTIFICATION_SENDER_*_ENABLED` | `false` | 실 sender를 모두 끄면 mock sender가 모든 채널을 맡는다. |

story-service의 판정 임계값과 judge 종류, ai-service의 `min-new-articles`는 기본값 그대로다.

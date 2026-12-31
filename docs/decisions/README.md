# ADR 목록

ADR 번호의 원장이다. `docs/decisions/`에 있는 ADR과 `geonheeryu/kachi-adr-archive`로 옮긴 ADR을 모두 적는다. 목록을 고치는 규칙은 [문서 지도](../README.md)의 ADR 규칙 절에 있다.

| ADR | 요약 |
| --- | --- |
| [001. user-service에 Keyword 포함](https://github.com/geonheeryu/kachi-adr-archive/blob/main/001-user-service에-keyword-포함.md) | Keyword 경계 결정 |
| [002. ArchUnit으로 아키텍처 검증](https://github.com/geonheeryu/kachi-adr-archive/blob/main/002-archunit으로-아키텍처-검증.md) | 아키텍처 규칙 자동 검증 결정 |
| [003. UUID v7과 ID Value Object 사용](https://github.com/geonheeryu/kachi-adr-archive/blob/main/003-uuid-v7과-id-value-object-사용.md) | 식별자 생성 전략과 타입 분리 결정 |
| [004. JWT Access/Refresh Token 정책](https://github.com/geonheeryu/kachi-adr-archive/blob/main/004-jwt-access-refresh-token-정책.md) | 토큰 분리, TTL, secret 관리, claim 범위 결정(일부 ADR 067로 대체) |
| [005. 로컬 인프라 Docker Compose 구성](https://github.com/geonheeryu/kachi-adr-archive/blob/main/005-로컬-인프라-docker-compose-구성.md) | 로컬 MySQL/Redis/MongoDB 실행 구성과 Docker Compose 분리 기준(일부 ADR 053으로 대체) |
| [006. OAuth2 로그인 흐름](https://github.com/geonheeryu/kachi-adr-archive/blob/main/006-oauth2-로그인-흐름.md) | OAuth2 provider 응답 정규화, 사용자 식별, token 발급 흐름(일부 ADR 079로 대체) |
| [007. user-service 운영성 기본 설정](https://github.com/geonheeryu/kachi-adr-archive/blob/main/007-user-service-운영성-기본설정.md) | health endpoint, graceful shutdown 기본 설정(일부 ADR 052로 대체) |
| [008. collector-service 뉴스 수집 실행 모델](https://github.com/geonheeryu/kachi-adr-archive/blob/main/008-collector-service-뉴스-수집-실행-모델.md) | scheduler/internal API 진입점과 단일 인스턴스 lock 결정 |
| [009. 외부 뉴스 provider 연동 기준](https://github.com/geonheeryu/kachi-adr-archive/blob/main/009-외부-뉴스-provider-연동-기준.md) | Google RSS, Naver, Finnhub provider 설정과 credential 기본 정책 |
| [010. ai-service 초기 설계](010-ai-service-초기-설계.md) | AI 처리 단위, 실행 모델, 저장 정책, LLM provider 연동 기준 |
| [011. ai-service newsHash 요약 중복 방지](https://github.com/geonheeryu/kachi-adr-archive/blob/main/011-ai-service-newsHash-요약-중복-방지.md) | 요약 입력 묶음 식별 hash와 중복 저장 방지 결정(일부 ADR 035로 대체) |
| [012. notification-service 초기 모듈 설계](https://github.com/geonheeryu/kachi-adr-archive/blob/main/012-notification-service-초기-모듈-설계.md) | notification contract/core/service/worker 모듈 경계와 런타임 분리 기준(일부 ADR 050으로 대체)(일부 ADR 061로 대체)(일부 ADR 062로 대체) |
| [013. notification 요청 접수와 dispatch 발행 흐름](https://github.com/geonheeryu/kachi-adr-archive/blob/main/013-notification-request-service-outbox-dispatch-flow.md) | notification.requested 접수, outbox 저장, notification.dispatch 발행 흐름 |
| [014. notification dispatch 실패 분류와 Kafka retry 연결](https://github.com/geonheeryu/kachi-adr-archive/blob/main/014-notification-dispatch-retry-classification.md) | vendor 실패 분류, Kafka retry/DLT 연결, dispatch finalize CAS 기준 |
| [015. notification outbox 발행 보장과 recovery 정책](https://github.com/geonheeryu/kachi-adr-archive/blob/main/015-notification-outbox-publish-runtime.md) | outbox publish claim, stale PUBLISHING 회수, DEAD 복구 정책(일부 ADR 050으로 대체)(일부 ADR 054로 대체) |
| [016. notification-worker vendor sender 구조와 설정 구성](https://github.com/geonheeryu/kachi-adr-archive/blob/main/016-notification-worker-vendor-sender-구조.md) | Slack/Discord/Telegram sender 구조와 non-secret/secret 설정 분리(일부 ADR 061로 대체) |
| [017. MongoDB replica set 전환과 트랜잭션 전제](https://github.com/geonheeryu/kachi-adr-archive/blob/main/017-mongodb-replica-set-전환과-트랜잭션-전제.md) | MongoDB multi-document transaction을 위한 로컬 replica set 전환과 transaction boundary 원칙(일부 ADR 053으로 대체) |
| [018. 재시도 폭주 방지와 복구 트래픽 제어](https://github.com/geonheeryu/kachi-adr-archive/blob/main/018-재시도-폭주-방지와-복구-트래픽-제어.md) | retry storm, retry budget, 서킷 브레이커, slow start, bulkhead 공통 설계 원칙(일부 ADR 034로 대체)(일부 ADR 061로 대체) |
| [019. notification 운영 모니터링 및 관측성 설계](019-notification-운영-모니터링-및-observability-설계.md) | notification metric contract, Prometheus/Grafana, 후속 trace/log 설계(일부 ADR 056으로 대체)(일부 ADR 057로 대체)(일부 ADR 060으로 대체) |
| [020. ai-service scheduler 실행 모델과 요약 window](020-ai-service-scheduler-실행-모델과-요약-window.md) | scheduler/internal API 실행 모델, 중복 실행 방지, 반복 실패 대상 격리와 해제, 요약 window를 두지 않음(일부 ADR 069로 대체) |
| [021. ai-service LLM 실패 분류와 서킷 브레이커, failover, 요약 대상 격리](https://github.com/geonheeryu/kachi-adr-archive/blob/main/021-ai-service-llm-실패-분류와-provider-circuit-breaker.md) | 실패의 책임·지속 두 축을 소비처가 쓰는 규칙: 서킷 기록, hold, cooldown, 전 후보 합의 격리, tick 조기 중단, 순차 failover(일부 ADR 092로 대체)(일부 ADR 094로 대체) |
| [022. ai-service outbox와 이벤트 발행 보장](https://github.com/geonheeryu/kachi-adr-archive/blob/main/022-ai-service-outbox와-이벤트-발행-보장.md) | 요약/격리 이벤트 outbox, claim/finalize CAS, publish 실패 분류와 재시도(일부 ADR 034로 대체)(일부 ADR 069로 대체) |
| [023. ai-service 도메인 이벤트 발행과 ai-contract](https://github.com/geonheeryu/kachi-adr-archive/blob/main/023-ai-service-도메인-이벤트-발행과-ai-contract.md) | `ai.*` topic과 계약 모듈, Kafka 발행 실패 분류, producer timeout, relay와 발행 어댑터 스위치 분리(일부 ADR 034로 대체) |
| [024. 상태 전이 aggregate 불변화와 finalize CAS](https://github.com/geonheeryu/kachi-adr-archive/blob/main/024-상태-전이-aggregate-불변화와-finalize-cas.md) | notification aggregate 불변 전환, outbox finalize의 claim CAS, ai-service와 남기는 차이 |
| [025. 키워드 구독과 알림 라우팅](025-키워드-구독과-알림-라우팅.md) | 구독·채널 바인딩 소유권, 키워드 identity 정규화, notification routing fan-out, 홉별 멱등 키, 주소 참조 |
| [026. 키워드 identity와 구독, 채널 바인딩](https://github.com/geonheeryu/kachi-adr-archive/blob/main/026-키워드-identity와-구독-채널-바인딩.md) | canonical 키워드와 구독 분리, 정규화 규칙, 채널 바인딩 생명주기와 주소 암호화, internal API 계약(일부 ADR 068로 대체) |
| [027. 알림 라우팅 서비스](027-알림-라우팅.md) | routing을 독립 모듈·프로세스로, `notification.requested` 계약 연결, RoutingJob 멱등과 진행 커서, 결정적 requestId, 수신자별 본문, 격리 알림 수신자(일부 ADR 035로 대체)(일부 ADR 053으로 대체)(일부 ADR 070으로 대체) |
| [028. 발송 직전 주소 조회와 스킵](https://github.com/geonheeryu/kachi-adr-archive/blob/main/028-발송-직전-주소-조회와-스킵.md) | worker의 `(recipientId, channel)` 주소 조회와 Redis 캐시, 없는 수신자의 스킵(SUPPRESSED), `sent:{requestId}` 발송 직전 가드, 전역 webhook 설정 삭제(일부 ADR 060으로 대체) |
| [029. 전체 사이클 검증과 e2e-test 모듈](https://github.com/geonheeryu/kachi-adr-archive/blob/main/029-전체-사이클-검증과-e2e-test-모듈.md) | 모듈별 Kafka 계약 통합 테스트, 서비스 일곱 개를 컨테이너로 띄우는 `e2e-test` 모듈과 별도 task, skip/실패 규칙, 스모크 절차(일부 ADR 067로 대체)(일부 ADR 070으로 대체) |
| [030. ai-service LLM 호출 단위, 실패 분류, 실호출 검증](https://github.com/geonheeryu/kachi-adr-archive/blob/main/030-ai-service-llm-호출-단위와-실패-분류와-실호출-검증.md) | API 규격·제공자·모델·용도 enum과 yaml의 경계, 전략·데코레이터·컴포지트 세 층 조립, 실패의 책임·지속 두 축, 프롬프트 버전을 코드에, `src/realTest` 소스셋과 운영 API(일부 ADR 069로 대체)(일부 ADR 091로 대체)(일부 ADR 092로 대체)(일부 ADR 094로 대체) |
| [031. 요약 단위를 키워드에서 story로](https://github.com/geonheeryu/kachi-adr-archive/blob/main/031-요약-단위를-키워드에서-story로.md) | TDT 틀에서 같은 사건의 기사를 story로 묶는 방향, 세 층의 중복 제거, 모델 네 종류(임베딩·판정기·생성형·벡터 저장소)의 역할, 서비스 경계와 데이터 소유, 벡터 색인은 파생 캐시 |
| [032. collector 기사 이벤트 발행과 collector-contract](https://github.com/geonheeryu/kachi-adr-archive/blob/main/032-collector-기사-이벤트-발행과-collector-contract.md) | 발췌문·URL 정규화 기사 모델, collector outbox와 relay, `collector.news.collected` 계약과 compact+delete topic, 발행·relay 스위치 분리(일부 ADR 034로 대체) |
| [033. story-service 조립](033-story-service-조립.md) | story·기사 사본 도메인, 골드셋으로 정한 2단계 판정 임계값, Mongo 먼저 색인 다음의 이중 쓰기, 닫기·병합·정리와 색인 자가 수리, Qdrant gRPC 채택 측정, delete 정책 topic 둘(일부 ADR 069로 대체)(일부 ADR 073으로 대체) |
| [034. ai-service story 요약](034-ai-service-story-요약.md) | story·기사 사본으로 요약, 미요약 수 즉시 트리거와 대기 상한 tick, `(storyId, version)` 멱등과 story CAS, `developmentKind`별 발행, story 격리, `ai.summary.created` schemaVersion 2(일부 ADR 045로 대체)(일부 ADR 056으로 대체)(일부 ADR 059로 대체)(일부 ADR 069로 대체)(일부 ADR 082로 대체)(일부 ADR 083으로 대체)(일부 ADR 094로 대체) |
| [035. notification-routing의 story 요약 소비와 storyId 멱등](035-notification-routing-story-요약-소비와-storyId-멱등.md) | schemaVersion 2만 소비, `{storyId}:{version}` 멱등, 구독 수신자 페이지 조회와 진행 커서의 조건부 저장, 수신자별 본문, story 격리 알림, 발행 스위치, 키워드 요약 경로 폐지(일부 ADR 059로 대체) |
| [036. 실행 lock 포트 분리와 lock 범위](https://github.com/geonheeryu/kachi-adr-archive/blob/main/036-실행-lock-포트-분리와-lock-범위.md) | 중복 실행 방지를 `ExecutionLockPort`로 분리, 실행 단위마다 `INSTANCE`·`CLUSTER` 범위 선언, outbox relay가 `INSTANCE`인 이유 |
| [037. 코드 리뷰 2단 구성](https://github.com/geonheeryu/kachi-adr-archive/blob/main/037-코드-리뷰-2단-구성.md) | PR 전 지침 리뷰어와 결함 리뷰어, PR 뒤 CI 검토 봇, 등급과 소명, PR 본문 형식, 2회차 왕복 상한, 승인 없는 기능 브랜치 push와 사람만 하는 병합, 워크플로 보안 기준(일부 ADR 042로 대체)(일부 ADR 047로 대체)(일부 ADR 049로 대체) |
| [041. PR 위험 등급과 레이블](https://github.com/geonheeryu/kachi-adr-archive/blob/main/041-pr-위험-등급과-레이블.md) | 경로와 파일 상태로 계산하는 PR 등급 넷, `risk:` 레이블과 등급 코멘트, `main`의 스크립트와 규칙으로 계산하는 `pull_request` 워크플로(일부 ADR 042로 대체)(일부 ADR 047로 대체)(일부 ADR 049로 대체) |
| [042. 리뷰봇 실무 구성](https://github.com/geonheeryu/kachi-adr-archive/blob/main/042-리뷰봇-실무-구성.md) | 리뷰봇 구성 요소를 실무 사례로 다시 고른 결정: 1단 리뷰어 모델, 2단 지침 출처, 확인 단계, push gate, 결함 기록과 측정(일부 ADR 047로 대체)(일부 ADR 049로 대체) |
| [043. 문서 층과 ADR 수명](https://github.com/geonheeryu/kachi-adr-archive/blob/main/043-문서-층과-adr-수명.md) | 현행 문서·변경 스펙(Issue)·결정 이유의 세 층, 미구현·현행 표시, 끝난 ADR의 보관 저장소 이관과 수정 범위, ADR 목록을 번호 원장으로(일부 ADR 048로 대체) |
| [044. 변경 스펙 이슈](044-변경-스펙-이슈.md) | 이슈 종류 넷과 형식의 네 자리, `issues` 이벤트 형식 검사, 스크립트가 쓰는 신호 이슈, 발행과 착수의 승인, 공개 저장소의 입력 통제(일부 ADR 047로 대체)(일부 ADR 048로 대체) |
| [045. 마지막 발행 본문과 같은 요약 버전의 전개 종류](045-마지막-발행-본문과-같은-요약-버전의-전개-종류.md) | LLM이 `DEVELOPMENT`로 판정해도 본문이 가장 최근 `DEVELOPMENT` 버전과 글자까지 같고 새 키워드가 없으면 `NO_CHANGE`, 비교 기준 조회 index, 버전 수 지표의 `judged` tag, 같은 본문을 받지 않은 구독자에게만 보내는 요약 이벤트 |
| [046. 보관 저장소 PR의 자동 병합](https://github.com/geonheeryu/kachi-adr-archive/blob/main/046-보관-PR-자동-병합.md) | 이관 사본인 보관 PR을 kachi `main`의 검사기로 대조해 보관 저장소 워크플로가 스쿼시 병합, 대상은 소유자의 같은 저장소 PR 중 루트 ADR 추가만, `pull_request_target`과 head SHA 고정 |
| [047. 루프 실행기와 병합 정책](047-루프-실행기와-병합-정책.md) | `ready` 이슈로 시작하는 GitHub Actions 실행기와 GitHub App 신원, 작성 job과 쓰기 job 분리, `main`의 정책이 내는 `merge-policy` status와 GitHub auto-merge, 종류별 observe와 넓히는 조건, 자동 병합 Slack 알림과 주간 요약 |
| [048. 부모 이슈의 단계 목록과 이슈 없는 PR](048-부모-이슈의-단계-목록과-이슈-없는-PR.md) | 부모 이슈 본문의 `단계` 항목과 줄 끝의 PR·하위 이슈 번호, 세션 단계의 스펙을 담는 부모 이슈 코멘트, 루프에 맡기는 단계에만 만드는 하위 이슈, 마지막 단계 PR이 닫는 부모, 위험 등급 `low` PR의 이슈 면제 |
| [049. 봇 요약의 모양과 결과 필드, 확인 단계의 세부](https://github.com/geonheeryu/kachi-adr-archive/blob/main/049-봇-요약-모양과-결과-필드와-확인-단계.md) | 병합하는 사용자가 정할 것부터 보이는 2단 요약과 접는 검토 기록, 지적의 제목·조건·원인 필드, `main`의 스크립트가 내는 결과 스키마와 시스템 프롬프트, 새 P0·P1만 보는 확인 단계, 재발과 연속으로 정하는 회차 상한 |
| [050. 멈춘 알림의 자동 재발행과 종료](050-멈춘-알림의-자동-재발행과-종료.md) | 멈춘 알림을 `REQUESTED`로 되돌려 outbox로 다시 발행, sent 가드가 풀리기 전에 `DEAD`로 종료, 알림마다 발행이 끝나지 않은 outbox 하나(일부 ADR 054로 대체)(일부 ADR 060으로 대체)(일부 ADR 062로 대체) |
| [052. user-service 지표 경로의 공개 범위](https://github.com/geonheeryu/kachi-adr-archive/blob/main/052-user-service-지표-경로의-공개-범위.md) | `/actuator/prometheus`를 같은 포트에서 인증 없이 열고 외부 공개는 앞단의 네트워크가 막음, 관리용 포트 분리와 scrape 토큰을 고르지 않은 까닭 |
| [053. 알림 저장소의 MySQL 전환](053-알림-저장소의-MySQL-전환.md) | notification의 세 서비스를 MySQL 8.4에 저장, 조건으로 찾기와 날짜 단위 삭제와 여러 건씩 가져가기를 기준으로 한 MongoDB와의 비교 |
| [054. 발행 여부는 outbox에만 기록](054-발행-여부는-outbox에만-기록.md) | 발행 결과를 알림의 상태에 반영하지 않음, worker는 `REQUESTED`와 `RETRY_WAIT`에서 claim, 재발행 대상과 복구 조건(일부 ADR 062로 대체) |
| [055. notification-service와 worker의 DB 공유](https://github.com/geonheeryu/kachi-adr-archive/blob/main/055-notification-service와-worker의-DB-공유.md) | 한 도메인 모델을 나눠 실행하는 두 프로세스가 DB 하나를 씀, DB를 나누는 때 |
| [056. outbox 밀림을 주기 조회와 시각으로 측정](https://github.com/geonheeryu/kachi-adr-archive/blob/main/056-outbox-밀림을-주기-조회와-시각으로-측정.md) | 측정 작업이 가장 오래된 행의 생성 시각을 저장하고 나이는 지표를 읽을 때 계산, 측정이 멈춘 것을 알리는 지표, scrape 때 DB를 조회하지 않는 까닭 |
| [057. 외부 호출과 구간 시간의 timer에만 bucket을 둠](https://github.com/geonheeryu/kachi-adr-archive/blob/main/057-외부-호출과-구간-시간의-timer에만-bucket을-둠.md) | 목표 수치보다 먼저 처리 시간을 잼, bucket을 두는 timer와 경계를 정하는 근거, 모든 timer에 두지 않는 까닭 |
| [058. 수집 시각을 이벤트에 실어 도착까지 측정](https://github.com/geonheeryu/kachi-adr-archive/blob/main/058-수집-시각을-이벤트에-실어-도착까지-측정.md) | 가장 이른 수집 시각을 이벤트에 실어 worker가 전체 시간을 계산, 단계별 시간의 합과 분산 추적을 고르지 않은 까닭 |
| [059. 인프라 지표는 exporter와 전용 network로 수집](https://github.com/geonheeryu/kachi-adr-archive/blob/main/059-인프라-지표는-exporter와-전용-network로-수집.md) | Kafka·MySQL·MongoDB·Redis exporter, 전용 network, 소비 그룹의 lag를 broker에서 읽는 까닭 |
| [060. 나갔는지 모르는 발송은 `OUTCOME_UNKNOWN`으로 종결](060-나갔는지-모르는-발송은-OUTCOME_UNKNOWN으로-종결.md) | 결과 불명을 자동으로 다시 보내지 않는 새 종착 상태, `DEAD`와 `SUPPRESSED`의 뜻이 좁아짐, 다시 보낼지는 운영자가 정함 |
| [061. 요청을 쓰기 시작했는지로 보내지 못함을 판정](https://github.com/geonheeryu/kachi-adr-archive/blob/main/061-요청을-쓰기-시작했는지로-보내지-못함을-판정.md) | 요청 쓰기를 시작하기 전의 실패와 429, 5xx만 재시도, 504와 524는 결과 불명, HTTP connector의 decorator가 단계를 기록 |
| [062. 운영자 재발송은 새 알림으로 접수](https://github.com/geonheeryu/kachi-adr-archive/blob/main/062-운영자-재발송은-새-알림으로-접수.md) | 원래 알림의 내용으로 새 알림을 만들어 자동 발송의 중복 방지를 그대로 둠, `SENT`도 다시 보냄, `DEAD` 복구를 없앰 |
| [063. 알림 저장소의 SQL은 jOOQ로 작성](063-알림-저장소의-SQL은-jOOQ로-작성.md) | Flyway를 적용한 MySQL 컨테이너에서 만든 타입으로 SQL을 씀, `JdbcClient`와 JPA를 고르지 않은 까닭, 만든 코드를 커밋하지 않는 까닭 |
| [064. 알림 저장소는 JDBC를 전용 platform thread로 부름](064-알림-저장소는-JDBC를-전용-platform-thread로-부름.md) | R2DBC와 virtual thread를 재서 견준 결과, 취소했을 때의 안전, HikariCP `autoCommit`을 끄는 까닭 |
| [065. 탈퇴하면 사용자 행을 지우고 사용자 id와 탈퇴 시각만 저장](065-탈퇴하면-사용자-행을-지우고-사용자-id와-탈퇴-시각만-저장.md) | `withdrawn_users`가 파기 기록을 겸함, 재가입은 새 사용자 id, 이메일을 암호화해 보관하는 안과 세 컬럼을 비우는 안을 고르지 않은 이유(일부 ADR 074로 대체) |
| [066. 카카오 연결 해제는 대기 행을 저장하고 뒤에서 호출](066-카카오-연결-해제는-대기-행을-저장하고-뒤에서-호출.md) | 카카오 장애와 관계없이 탈퇴가 끝남, 회원번호는 최대 5일 보관, 탈퇴 요청 안에서 부르는 안을 고르지 않은 이유 |
| [067. 로그인 토큰은 user-service의 개인 키로 서명](https://github.com/geonheeryu/kachi-adr-archive/blob/main/067-로그인-토큰은-user-service의-개인-키로-서명.md) | RSA 개인 키는 user-service만 갖고 검증하는 서비스는 공개 키를 주소로 받음, `kid`·`iss`·`aud` 확인, 키를 바꾸는 순서 |
| [068. 서비스 간 호출은 호출자마다 다른 토큰으로 인증](https://github.com/geonheeryu/kachi-adr-archive/blob/main/068-서비스-간-호출은-호출자마다-다른-토큰으로-인증.md) | 호출자마다 다른 `X-Internal-Token`과 허락한 경로, 받는 서비스는 해시만 가짐, 모두 같은 값과 짧은 토큰과 mTLS를 고르지 않은 이유 |
| [069. 운영 API는 /admin 아래에 두고 서비스마다 관리자 토큰을 확인](https://github.com/geonheeryu/kachi-adr-archive/blob/main/069-운영-API는-admin-아래에-두고-서비스마다-관리자-토큰을-확인.md) | 사람이 부르는 API는 `/admin`, 서비스가 부르는 API는 `/internal`, 서비스마다 `ADMIN` 역할을 확인하고 적지 않은 경로는 거부 |
| [070. 관리자는 이메일과 비밀번호로 로그인](https://github.com/geonheeryu/kachi-adr-archive/blob/main/070-관리자는-이메일과-비밀번호로-로그인.md) | `users`의 `LOCAL` 계정과 `admin_credentials`, 설정의 이메일과 비밀번호로 기동할 때 계정을 맞춤, 연속으로 실패하면 거부(일부 ADR 074로 대체)(일부 ADR 075로 대체)(일부 ADR 087로 대체)(일부 ADR 089로 대체) |
| [071. 발행 48시간을 넘긴 기사는 수집하지 않음](https://github.com/geonheeryu/kachi-adr-archive/blob/main/071-발행-48시간을-넘긴-기사는-수집하지-않음.md) | 수집할 때 거름, story를 닫는 기준과 같은 값, 24시간과 story-service에서 거르는 안을 고르지 않은 이유 |
| [072. 사진 설명만 내는 언론사의 Naver 기사는 언론사 코드로 거름](https://github.com/geonheeryu/kachi-adr-archive/blob/main/072-사진-설명만-내는-언론사의-Naver-기사는-언론사-코드로-거름.md) | Naver 뉴스 주소의 언론사 코드 077과 091을 제외, 제목의 언어와 길이로 거르는 안을 고르지 않은 이유 |
| [073. story의 병합과 부착은 기사 쌍의 코사인으로 판정](https://github.com/geonheeryu/kachi-adr-archive/blob/main/073-story의-병합과-부착은-기사-쌍의-코사인으로-판정.md) | 기사 쌍 평균 코사인을 centroid의 내적으로 계산, 점수에서 centroid를 뺌, 분리 요청의 확인도 같은 값으로 바꿈, 규칙 다섯을 저장된 기사로 재현한 비교 |
| [074. 관리자는 전용 테이블에 두고 아이디와 비밀번호로 로그인](074-관리자는-전용-테이블에-두고-아이디와-비밀번호로-로그인.md) | `users`와 나눈 `admins`, 이메일 대신 로그인 아이디, 설정을 바꿔도 유지되는 식별자와 채널 바인딩, 관리자의 이메일을 비우는 안과 지어내는 안을 고르지 않은 이유 |
| [075. 관리자 로그인은 아이디가 맞을 때만 비밀번호를 비교함](https://github.com/geonheeryu/kachi-adr-archive/blob/main/075-관리자-로그인은-아이디가-맞을-때만-비밀번호를-비교함.md) | 로그인 요청이 몰려도 다른 API가 답하게 함, 실패를 바로 답해 걸리는 시간으로 아이디가 드러나는 점을 감수함, 늦게 답하는 안과 요청마다 해시를 계산하는 안을 고르지 않은 이유(일부 ADR 089로 대체) |
| [076. Google 검색어에 48시간의 기간 조건을 붙임](https://github.com/geonheeryu/kachi-adr-archive/blob/main/076-Google-검색어에-48시간의-기간-조건을-붙임.md) | 관련도 순 100건에서 새 기사가 빠지지 않게 `when:`을 붙임, 조건 없이 거르기만 하는 안을 고르지 않은 이유 |
| [077. Naver 요청은 새 기사의 발췌문을 찾는 데 먼저 씀](077-Naver-요청은-새-기사의-발췌문을-찾는-데-먼저-씀.md) | 새 기사는 Google에서 찾고 제목으로 Naver의 발췌문을 찾음, 남은 요청으로 키워드 검색, 여러 쪽과 날짜를 붙인 검색어와 본문 읽기를 고르지 않은 이유 |
| [078. 로그인 토큰은 gateway가 세션에 보관](078-로그인-토큰은-gateway가-세션에-보관.md) | 브라우저에는 토큰을 주지 않고 Redis의 세션에 저장, 세션은 gateway의 Redis 계정만 읽음, 세션마다 재발급을 하나로 묶음, 정해 둔 경로만 전달, 암호화한 쿠키와 서비스가 직접 주는 쿠키를 고르지 않은 이유(일부 ADR 085로 대체)(일부 ADR 089로 대체) |
| [079. 로그인 결과는 한 번만 쓰는 코드로 gateway에 전달](079-로그인-결과는-한-번만-쓰는-코드로-gateway에-전달.md) | 토큰을 주소에 싣지 않음, 코드를 로그인한 브라우저에 묶음, authorization server와 응답 헤더로 넘기는 안을 고르지 않은 이유 |
| [080. 웹 화면은 React와 TypeScript로 작성](080-웹-화면은-React와-TypeScript로-작성.md) | `web/`의 React와 TypeScript, Gradle task로 빌드와 검사, Next.js와 Thymeleaf를 고르지 않은 이유 |
| [081. 화면 파일은 gateway가 API와 같은 출처에서 제공](081-화면-파일은-gateway가-API와-같은-출처에서-제공.md) | 다른 출처의 요청을 허용하지 않음, CDN을 고르지 않은 이유 |
| [082. 첫 요약은 10분만 기다림](https://github.com/geonheeryu/kachi-adr-archive/blob/main/082-첫-요약은-10분만-기다림.md) | 버전이 없는 story의 대기 상한 10분, 60분과 30분과 기다리지 않는 안을 고르지 않은 이유 |
| [083. story에 같은 제목이 있는 기사는 요약하지 않음](https://github.com/geonheeryu/kachi-adr-archive/blob/main/083-story에-같은-제목이-있는-기사는-요약하지-않음.md) | 새 키워드가 없는 같은 제목의 기사는 저장만 함, 제목의 비교 규칙, collector의 제목 중복 제거와 임베딩 유사도를 고르지 않은 이유 |
| [084. Naver 요청은 회차마다 상한을 두고 간격을 띄워 보냄](084-Naver-요청은-회차마다-상한을-두고-간격을-띄워-보냄.md) | 하루 한도의 90%를 회차 수로 나눈 상한, 초당 한도의 절반이 되는 간격, 하루에 보낸 수를 저장하는 안과 429를 받고 멈추는 안을 고르지 않은 이유 |
| [085. 로그인은 30일마다 다시 함](085-로그인은-30일마다-다시-함.md) | 쓰고 있는 세션도 로그인한 지 30일이 되면 끝냄, 90일과 제한 없음을 고르지 않은 이유 |
| [086. 관리자 화면은 사용자 화면과 다른 host에서 제공](086-관리자-화면은-사용자-화면과-다른-host에서-제공.md) | gateway 하나가 host로 두 화면을 나눔, 쿠키와 세션과 빌드를 나눔, 같은 host의 `/admin`과 관리자용 gateway를 따로 두는 안을 고르지 않은 이유 |
| [087. 관리자 로그인 API는 gateway만 호출](https://github.com/geonheeryu/kachi-adr-archive/blob/main/087-관리자-로그인-API는-gateway만-호출.md) | gateway의 서비스 토큰이 있어야 부르는 internal API, 누구나 부르는 API를 만들지 않는 이유 |
| [088. 관리자의 조작 기록은 조작한 서비스가 저장](088-관리자의-조작-기록은-조작한-서비스가-저장.md) | 조작과 기록을 한 트랜잭션으로 저장, 트랜잭션으로 묶을 수 없는 조작은 먼저 기록, gateway의 기록과 이벤트로 모으는 안과 로그를 고르지 않은 이유 |
| [089. 관리자의 로그인은 12시간 뒤 끝남](089-관리자의-로그인은-12시간-뒤-끝남.md) | 관리자의 refresh token, 1시간 쓰지 않거나 12시간이 지나면 끝남, 아이디나 비밀번호를 바꾸면 옛 토큰을 거부, 15분마다 끊는 안과 사용자와 같은 기간을 고르지 않은 이유 |
| [090. 계속 늘어나는 목록은 커서로 나눠 읽음](090-계속-늘어나는-목록은-커서로-나눠-읽음.md) | 앞 페이지의 마지막 위치부터 읽음, 전체 건수와 페이지 번호를 주지 않음, offset 방식과 견준 측정값과 고르지 않은 이유 |
| [091. LLM 후보의 순서는 조합의 이름으로 고름](091-LLM-후보의-순서는-조합의-이름으로-고름.md) | 환경 변수로 조합 하나를 고르고 마지막은 늘 로컬 모델, 고르지 않으면 외부로 부르지 않음, 후보 목록을 환경 변수에 적는 안과 Spring 프로파일과 외부 게이트웨이를 고르지 않은 이유 |
| [092. LLM 실패는 규격마다 오류의 종류까지 읽어 분류](092-LLM-실패는-규격마다-오류의-종류까지-읽어-분류.md) | HTTP 상태에 더해 오류의 `type`과 `error_code`를 읽음, 잔액과 한도는 계정 실패, 표에 없는 Claude의 400은 모델을 보류, 거절의 실패 코드를 새로 둠, 상태로만 나누는 안을 고르지 않은 이유 |
| [093. LLM의 출력 상한에 생각의 몫을 더함](093-LLM의-출력-상한에-생각의-몫을-더함.md) | 답의 상한에 모델마다 생각에 쓰는 token의 몫을 더해 보냄, 잘림은 끊겼다는 표시로만 판정, 답의 길이로 버리는 안을 고르지 않은 이유 |
| [094. 잠시 막힌 후보가 있으면 입력 탓으로 세지 않음](094-잠시-막힌-후보가-있으면-입력-탓으로-세지-않음.md) | rate limit의 cooldown이나 서킷으로 부르지 못한 후보가 있으면 묶음을 미룸, 계정 문제로 보류한 후보는 판정에서 뺌, 막힌 후보를 모두 세는 안을 고르지 않은 이유 |

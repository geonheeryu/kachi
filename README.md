# Kachi

> 관심 키워드 기반 뉴스 수집, AI 요약, 알림 발송 서비스

---

## 1. 프로젝트 개요

Kachi는 사용자가 등록한 관심 키워드를 기준으로 뉴스와 시장 데이터를 수집하고, AI로 키워드를 확장하거나 뉴스를 요약한 뒤, Slack/Discord/Telegram 같은 외부 채널로 알림을 발송하는 서비스다.

---

## 2. 기술 스택

| 영역 | 기술 | 버전 |
| --- | --- | --- |
| Language | Kotlin | 2.2.21 |
| Language | Java | 21 |
| Framework | Spring Boot | 4.0.6 |
| Build | Gradle Kotlin DSL | - |
| Database | MySQL, MongoDB | - |
| Cache / Messaging | Redis, Kafka | - |
| Web | React, TypeScript | 19, 6.0 |
| Architecture | Hexagonal Architecture, Domain Model Pattern | - |

세부 기술 선택과 트레이드오프는 [문서](./docs)를 기준으로 관리한다.

---

## 3. 서비스 구조

| 서비스 | 언어 | 프레임워크 | DB | 역할 |
| --- | --- | --- | --- | --- |
| `gateway` | Kotlin | Spring MVC, Spring Cloud Gateway | Redis | 화면 파일을 주고, 브라우저의 로그인 세션을 맡고, 정해 둔 경로만 서비스로 전달 |
| `user-service` | Kotlin | Spring MVC | MySQL | 사용자 인증, 사용자 상태, 키워드 구독, 채널 바인딩 관리 |
| `collector-service` | Kotlin | WebFlux | MongoDB | 뉴스/시장 데이터 수집 |
| `story-service` | Kotlin | WebFlux | MongoDB, Qdrant | 기사를 같은 사건 단위 story로 조립, story 이벤트 발행 |
| `ai-service` | Kotlin | WebFlux | MongoDB | 키워드 확장, story 요약 |
| `notification-service` | Kotlin | WebFlux | MySQL, MongoDB, Redis, Kafka | 알림 요청 접수, outbox 발행, Slack/Discord/Telegram 발송 |
| `history-service` | Java | Spring Batch | MySQL | 사용자 활동/알림/요약 이력 적재 및 통계 집계 |

---

## 4. 데이터 흐름

```text
user-service
  └─ 키워드 구독·채널 바인딩 등록/관리
      -> collector-service: 활성 키워드 조회(HTTP internal) 후 뉴스 수집, `collector.news.collected` 발행
          -> story-service: 기사를 같은 사건 단위 story로 조립, `story.article.attached`·`story.merged` 발행
              -> ai-service: story 이벤트를 받아 LLM으로 요약 버전 생성, `ai.summary.created`·`ai.story.split-requested`·`ai.story.quarantined`·`ai.story.articles-excluded` 발행
                  -> notification-routing: 구독 수신자·관리자 x 채널로 fan-out해 `notification.requested` 발행
                      -> notification-service: 알림 접수, outbox 발행
                          -> notification-worker: Slack/Discord/Telegram 발송
                              -> history-service: 이력 적재 / 통계 집계 (미구현)
```

서비스 간 경계와 전체 데이터 흐름은 [도메인모델.md의 컨텍스트 맵](./docs/도메인모델.md)을
기준으로 관리한다. 키워드 확장(ai)은 설계만 존재하고 비활성 상태다.

---

## 5. 구현 범위

도메인 세부 규칙은 [도메인 모델](./docs/도메인모델.md)을 기준으로 관리한다.  
설계 결정의 배경과 trade-off는 [decisions](./docs/decisions)에 기록한다.

| 서비스 | 구현 범위 | 상세 문서 |
| --- | --- | --- |
| `gateway` | 화면 파일 제공, Redis 로그인 세션, 토큰 재발급, 로그아웃, CSRF 방어, user-service의 사용자 API와 소셜 로그인 경로, notification-service의 받은 알림 조회 전달 구현 | [gateway README](./gateway/README.md) |
| `user-service` | 사용자, canonical 키워드·구독, 채널 바인딩(암호화 주소, Telegram 연결 링크), 활성 키워드·구독·바인딩 internal API, OAuth2/JWT, refresh token, MySQL/Redis 저장소 구현 | [user-service README](./user-service/README.md) |
| `collector-service` | 뉴스 도메인, Google/Naver/Finnhub provider, user-service 키워드 조회, MongoDB 저장, scheduler/운영 API 실행 진입점, 기사 outbox 기록과 relay의 `collector.news.collected` 발행(`collector-contract` 모듈) 구현 | [collector-service README](./collector-service/README.md) |
| `story-service` | story·기사 사본·판정 기록 도메인, TEI 임베딩·판정기 adapter와 서킷, Qdrant gRPC 후보 색인, `collector.news.collected` 소비와 2단계 판정 조립, 닫기·병합·색인 정리 주기 작업, 조회·병합·분리·색인 재구축·outbox 운영 API, `ai.story.split-requested` 소비와 자동 분리, outbox relay의 `story.article.attached`/`story.merged`/`story.split`/`story.split-rejected` 발행(`story-contract` 모듈) 구현 | [story-service README](./story-service/README.md) |
| `ai-service` | `story.article.attached`/`story.merged`/`story.split`/`story.split-rejected` 소비, story·기사 사본, 요약할 시각이 된 story를 맡아 `(storyId, version)` 요약 버전을 만드는 워커, 분리 요청과 기사 제외, story 격리, 이벤트 outbox와 relay의 `ai.summary.created`/`ai.story.split-requested`/`ai.story.quarantined`/`ai.story.articles-excluded` Kafka 발행(`ai-contract` 모듈). 공통: 키워드 확장과 AiRun 실행 기록, 용도별 후보 모델(enum)과 모델 단위 서킷·cooldown·hold, 순차 failover, 실패의 책임·지속 분류, 코드에 둔 프롬프트 버전, `src/realTest` 실호출 검증, story 요약 조회와 격리·outbox, LLM 모델 상태·reset·probe의 운영 API | [ai-service README](./ai-service/README.md) |
| `notification-service` | notification-routing/core/service/worker/contract 모듈 구성, `ai.summary.created`·`ai.story.quarantined`·`ai.story.articles-excluded` 소비와 구독 수신자·관리자 x 채널 fan-out(`notification.requested` 발행, storyId·version 멱등과 진행 커서), 요청 접수, MongoDB outbox, Kafka dispatch 발행, worker dispatch, mock/Slack/Discord/Telegram sender, retry/DLT 영속화와 운영 조회/폐기, stale PUBLISHING/PROCESSING 회수, DEAD 운영 조회/수동 복구 구현 | [notification 종합 문서](./docs/README-notification.md) |
| `history-service` | 미구현 | - |

---

## 6. 실행 / 검증

로컬 인프라 실행:

```sh
./scripts/infra.sh core start
```

Prometheus 실행:

```sh
./scripts/infra.sh prometheus start
```

Grafana는 아래 `cycle.sh`가 서비스와 함께 띄운다. 필수 키는 [docs/user-intervention.md](./docs/user-intervention.md) 1번에 있다.

모든 compose 파일은 `infra/docker-compose.yml`의 `kachi` project로 묶인다.
`docker compose -p kachi ps`로 전체 상태를 한 번에 확인하고, 조합한 파일에 `down`을 주면 함께 정리된다.

Grafana는 `http://localhost:3000`, Prometheus는 `http://localhost:9094`에서 확인한다.

설정은 두 층으로 나뉜다. `application.yaml`은 환경과 무관한 동작 정의와 함께
secret·서비스 간 URL·인스턴스 식별자를 `${ENV}` 형태로 요구하고, `application-local.yaml`은
인프라 접속 주소와 로컬 더미 값을 덮어쓴다. 그래서 `local`은 필수 키([docs/user-intervention.md](./docs/user-intervention.md) 1번)만 넣으면 뜨고,
다른 프로파일은 값이 빠지면 기동 시점에 실패한다. API 키·웹훅 URL 같은 secret만 env 파일에 둔다.

```
.env.example    필요한 키 목록. 값은 비어 있고 스크립트가 읽지 않는다.
.env            모든 프로파일 공통 secret (git 제외, 선택)
.env.<profile>  프로파일별 secret (git 제외). local 프로파일은 .env.local
```

```sh
cp .env.example .env.local
```

실행 스크립트는 `SPRING_PROFILES_ACTIVE`(기본 `local`)에 맞는 `.env.<profile>`과 `.env`를 읽는다.
우선순위는 shell에 export한 값, `.env.<profile>`, `.env` 순이다.

```sh
./scripts/app.sh user-service start                        # local, .env.local
SPRING_PROFILES_ACTIVE=dev ./scripts/app.sh user-service start   # dev, .env.dev
```

애플리케이션을 백그라운드에서 실행할 때는 루트의 실행 스크립트를 사용한다.
스크립트는 env 파일을 읽은 뒤 Gradle `bootRun`을 백그라운드에서 실행한다.

```sh
./scripts/infra.sh core start

./scripts/app.sh user-service start
./scripts/app.sh user-service status
./scripts/app.sh user-service logs
./scripts/app.sh user-service stop
```

전체 애플리케이션도 한 번에 관리할 수 있다.

```sh
./scripts/app.sh all start
./scripts/app.sh all status
./scripts/app.sh all stop
```

전체 사이클을 한 번에 띄워 실제 LLM·채널로 확인할 때는 `cycle.sh`를 쓴다.

- ai-service의 LLM 후보는 local 프로파일의 Ollama 하나라 먼저 준비됐는지 본다.
- 확인 절차는 [docs/전체-사이클-스모크.md](./docs/전체-사이클-스모크.md)에 있다.

```sh
./scripts/cycle.sh start
./scripts/cycle.sh status
./scripts/cycle.sh stop
```

인프라는 컴포넌트 하나 또는 애플리케이션별 그룹으로 관리한다.

```sh
./scripts/infra.sh mysql start
./scripts/infra.sh user start
./scripts/infra.sh notification status
./scripts/infra.sh core start
./scripts/infra.sh all stop
```

`user`는 MySQL·Redis, `collector`는 MongoDB, `ai`는 MongoDB·Kafka,
`notification`은 MySQL·MongoDB·Redis·Kafka, `story`는 MongoDB·Kafka·TEI 둘·Qdrant를 선택한다.
`tei`는 임베딩·판정기 컨테이너 둘이며 첫 기동에 가중치(각 2.3GB)를 받아 수 분이 걸린다.
`core`는 MySQL·Redis·MongoDB·Kafka, `all`은 core에 TEI·Qdrant·Prometheus·exporter 넷·Grafana까지 포함한다.
여러 애플리케이션이 같은 인프라를 공유하므로 그룹 `stop`은 해당 그룹에 속한 다른 애플리케이션에도 영향을 줄 수 있다.

프로세스 ID는 `.run/`, 출력은 `logs/`에 저장하며 두 디렉터리는 Git에서 제외한다.
`stop`은 Spring의 graceful shutdown을 위해 `SIGTERM`을 보내고 최대 30초 기다린 뒤 강제 종료한다.
`infra.sh start`는 healthcheck가 정의된 컨테이너가 준비될 때까지 기다린다.

테스트:

```sh
./gradlew :user-service:test
./gradlew :collector-service:test
./gradlew :story-service:test
./gradlew :ai-service:test
./gradlew :notification-core:test
./gradlew :notification-routing:test
./gradlew :notification-service:test
./gradlew :notification-worker:test
./gradlew :e2e-test:e2eTest
```

테스트 분류와 인프라 연동 테스트 기준은 [테스트 전략](./docs/테스트전략.md)을 따른다.

---

## 7. 문서

| 문서 | 내용 |
| --- | --- |
| [문서 지도](./docs/README.md) | docs/ 각 문서의 책임, 축 분담, 갱신 규칙 |
| [용어사전](./docs/용어사전.md) | Kachi 도메인 용어 정의 |
| [도메인 모델](./docs/도메인모델.md) | 도메인 이야기, 컨텍스트 맵, 컨텍스트별 상세 문서 index |
| [아키텍처](./docs/아키텍처.md) | 헥사고날 층 책임, 의존 규칙, API 버전 정책, ArchUnit 검증 방침 |
| [패키지 구조](./docs/패키지구조.md) | 층·포트·어댑터·config·테스트 소스셋의 패키지 배치 규칙 |
| [개발가이드](./docs/개발가이드.md) | 도메인/예외/어댑터/테스트 코드 관례와 네이밍 |
| [Notification](./docs/README-notification.md) | notification 파이프라인 종합: 모듈, 핵심 설계 요약, API, 운영 확장 설계 |
| [포트 구성](./docs/포트-구성.md) | 로컬 호스트 공개 포트, 컨테이너 인바운드 포트, 서비스 간 연결 계약 |
| [테스트 전략](./docs/테스트전략.md) | unit, slice, integration, e2e 테스트 분류와 인프라 테스트 기준 |
| [collector-service WebClient 설정](./docs/collector-webclient-설정.md) | 외부 뉴스 provider WebClient 설정값과 근거 |
| [알림 멱등 가드](./docs/알림-멱등-가드.md) | 알림이 한 번만 가게 하는 네 층의 가드와 각 층이 막는 상황 |
| [전체 사이클 스모크](./docs/전체-사이클-스모크.md) | 실제 LLM·채널로 수집에서 알림 수신까지 사람이 확인하는 절차 |
| [사람이 해야 하는 일](./docs/user-intervention.md) | CLI로 끝나지 않는 일의 목록 |
| 도메인 모델 컨텍스트별 문서 | [user](./docs/도메인모델-user.md), [collector](./docs/도메인모델-collector.md), [story](./docs/도메인모델-story.md), [ai](./docs/도메인모델-ai.md), [notification](./docs/도메인모델-notification.md), [history](./docs/도메인모델-history.md) |
| [ADR 목록](./docs/decisions/README.md) | 설계 결정의 번호, 요약, 대체 관계 |

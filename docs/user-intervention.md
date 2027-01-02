# 사람이 손으로 해야 하는 일

에이전트 세션은 이 저장소 안에서 명령을 실행하고 파일을 수정하는 일만 한다. 외부 서비스 콘솔, 비밀 값, 과금 계정, 컨테이너 기동 조건은 CLI만으로 처리할 수 없다. 이런 일이 생기면 세션은 사람을 기다리지 않고 여기에 기록한 뒤 다음 작업으로 넘어간다.

이 문서는 할 일 목록이다. 결정 이유와 절차는 각 항목이 가리키는 문서에 있다.

| 번호 | 일 | 성격 |
|---|---|---|
| 1 | `.env`·`.env.<profile>`의 실제 값 | 값이 바뀔 때마다 |
| 2 | Testcontainers 실행 조건 | 세션마다 |
| 3 | TEI·Qdrant 컨테이너 첫 기동 | 머신마다 한 번 |
| 4 | LLM 실호출 검증 계정, 원격 모델의 입력 예산, Claude와 Kimi의 API 키 | 과금 계정을 쓸 때, 요약 후보를 정할 때, 키가 만료되기 전 |
| 5 | 전체 사이클 스모크의 수신 확인 | 사이클 구성이 바뀔 때 |
| 6 | PR 검토 봇의 secret, `main` 보호, 병합 설정 | 저장소마다 한 번 |
| 7 | 이슈 입력 통제와 ADR 보관 저장소 | 6개월마다, 이관마다 |
| 8 | 자동 병합과 루프 실행기의 GitHub App, Slack 설정 | 저장소마다 한 번 |
| 9 | 2단 채점 세트의 실행 | 2단의 지침, 모델, 구성을 바꾸는 PR마다 |
| 10 | 웹 화면을 빌드하고 시험할 도구 | 머신마다 한 번 |
| 11 | Naver 검색 API의 새 조건 적용 | 2027-01-25에 한 번, key를 옮길 때 한 번 |
| 12 | Ollama 서버의 컨텍스트 크기와 동시 처리 수 | 머신마다 한 번 |

## 1. `.env`·`.env.<profile>`의 실제 값

- [ ] `.env.example`의 키 목록대로 실제 값을 넣는다. 키 목록은 `.env.example`이 기준이고, 읽는 순서는 루트 README 6장에 있다.
- [ ] `.env`·`.env.local`에서 `KACHI_COLLECTOR_SERVICE_BASE_URL` 줄을 지운다. ai-service는 collector-service를 호출하지 않아 이 키를 읽는 설정이 없다.
- [ ] `.env.local`에 키워드 알림을 받을 주소는 `KACHI_SUBSCRIBER_*`에, 관리자 알림용 Slack webhook은 `KACHI_ADMIN_SLACK_WEBHOOK_URL`에 넣는다. 두 키에 같은 주소를 넣으면 요약 알림과 격리 알림이 한 채널로 섞인다.
- [ ] `.env.local`에 아래 키 넷을 넣는다. 만드는 명령은 `.env.example`에 있다.

  | 키 | 읽는 곳 |
  |---|---|
  | `MYSQL_ROOT_PASSWORD` | MySQL 컨테이너 |
  | `MYSQL_PASSWORD` | MySQL 컨테이너, user-service |
  | `REDIS_PASSWORD` | Redis 컨테이너 |
  | `KACHI_USER_BINDING_KEY` | user-service |

  - 값이 비면 컨테이너는 로그에, `app.sh`는 화면에 키 이름을 남기고 기동에 실패한다.
- [ ] 서비스마다의 Redis 비밀번호를 `.env.local`에 넣는다. 값이 비면 그 서비스가 Redis에 접속하지 못한다.
  1. `./scripts/cycle.sh stop`으로 서비스와 Redis를 내린다.
  2. 저장소 루트에서 아래 명령을 한 번 실행한다. 비밀번호 넷을 만들어 `.env.local` 끝에 붙이고, 하나라도 이미 있으면 붙이지 않는다.

     ```sh
     (
       if grep -Eq '^(GATEWAY|USER_SERVICE|NOTIFICATION_SERVICE|NOTIFICATION_WORKER)_REDIS_PASSWORD=.' .env.local; then
         echo "서비스의 Redis 비밀번호가 .env.local에 이미 있다" >&2
         exit 1
       fi
       echo
       for service in GATEWAY USER_SERVICE NOTIFICATION_SERVICE NOTIFICATION_WORKER; do
         echo "${service}_REDIS_PASSWORD=$(openssl rand -hex 32)"
       done
     ) >> .env.local
     ```
  3. 서비스가 `REDIS_PASSWORD`로 접속한 적이 있으면, Redis의 모든 명령을 쓰는 계정의 비밀번호인 그 값도 새로 만들어 바꾼다.
  4. `./scripts/infra.sh redis start`로 Redis를 띄운다. 떠 있는 Redis의 `restart`는 바뀐 비밀번호를 적용하지 않는다.
- [ ] 위의 키를 바꿨거나, MySQL volume이 이미 있는 머신에서 처음 넣었으면 [비밀번호와 암호화 키 교체](../user-service/README.md#비밀번호와-암호화-키-교체)를 한 번 실행한다.
- [ ] `.env.local`에 `NOTIFICATION_ROUTING_MYSQL_PASSWORD`를 넣고 `./scripts/infra.sh mysql start`를 실행한다. 이 명령이 라우팅의 DB 계정을 만들고 비밀번호를 맞추며, 값이 비어 있으면 notification-routing이 DB에 접속하지 못해 뜨지 않는다. 비밀번호를 만드는 명령은 `.env.example`에 있다.
  - `kachi_notification_service`와 `kachi_notification_worker` 계정이 이미 있으면 `NOTIFICATION_SERVICE_MYSQL_PASSWORD`와 `NOTIFICATION_WORKER_MYSQL_PASSWORD`도 넣고 실행한다. 두 계정은 이 저장소에 공개된 옛 기본 비밀번호로 만들어졌을 수 있고, 값이 빈 계정의 비밀번호는 바뀌지 않는다.
- [ ] `.env.local`에 `MYSQL_EXPORTER_PASSWORD`와 `REDIS_EXPORTER_PASSWORD`를 넣는다. 하나라도 비면 `./scripts/cycle.sh start`가 키 이름을 남기고 실패한다. 만드는 명령은 `.env.example`에 있다.
- [ ] `.env.local`에 Grafana의 필수 키 셋을 넣는다. 하나라도 비면 Grafana가 뜨지 않는다.
  - `GRAFANA_ADMIN_PASSWORD`, `GRAFANA_SECRET_KEY`: 만드는 명령은 `.env.example`에 있다.
  - `GRAFANA_ALERT_SLACK_WEBHOOK_URL`: Slack 앱 관리 화면의 **Incoming Webhooks** > **Add New Webhook to Workspace**에서 장애 알람을 받을 채널을 골라 발급받는다. 관리자 알림과 한 채널에서 보려면 `KACHI_ADMIN_SLACK_WEBHOOK_URL`과 같은 값을 넣는다.
- [ ] Grafana를 띄운 적이 있는 머신에서 위의 비밀번호나 `GRAFANA_SECRET_KEY`를 처음 넣거나 바꿨으면 `./scripts/infra.sh grafana reset`을 한 번 실행한다. 옛 비밀번호와 옛 키로 저장한 값이 남은 Grafana volume을 지우는 명령이다.
- [ ] `.env.local`에 `KAKAO_ADMIN_KEY`를 넣는다. 값이 비면 `local`에서도 user-service가 기동하지 않는다.
  - [카카오 개발자 콘솔](https://developers.kakao.com/console/app)에서 카카오 로그인에 쓰는 앱을 고르고 **[앱]** > **[어드민 키]**의 키를 복사한다. 앱의 소유자만 볼 수 있다.
  - 키마다 호출할 수 있는 API와 호출 허용 IP를 따로 정한다. 호출할 수 있는 API에 카카오 로그인의 연결 해제가 들어 있어야 한다.
  - 배포한 서버에는 키를 하나 더 만들어 넣고, 그 키의 호출 허용 IP에 서버의 IP를 등록한다. 등록한 키는 다른 IP에서 쓸 수 없다.
- [ ] Google, Kakao, Naver의 개발자 콘솔에 등록한 소셜 로그인의 redirect 주소를 gateway의 주소로 바꾼다. 등록한 주소와 다르면 provider의 화면에서 로그인이 막힌다.
  - 예: `http://localhost:8088/login/oauth2/code/google`, `http://localhost:8088/login/oauth2/code/kakao`, `http://localhost:8088/login/oauth2/code/naver`
- [ ] `.env.local`에 로그인 토큰, 소셜 로그인 쿠키, 서비스 토큰, 관리자 계정의 값을 넣는다. 만드는 명령과 키 목록은 아래 "인증에 쓰는 값"에 있다.

직접 만드는 값은 MySQL과 Redis의 비밀번호, 바인딩 키, Grafana의 비밀번호와 암호화 키, 인증에 쓰는 값이다. 외부 서비스 계정에서 발급받는 값은 OAuth 클라이언트(Google, Kakao)와 카카오 어드민 키, 뉴스 provider(Naver, Finnhub), LLM provider(Anthropic, Moonshot, OpenRouter, Groq, Together, Cerebras, Mistral), 알림 채널(Slack·Discord 웹훅, Telegram 봇 토큰과 chat id)의 키와 주소다. 에이전트는 `.env.example`과 `scripts/`만 작성하고 실제 값은 넣지 않는다(`AGENTS.md` 작업 방식). 전역 훅이 `.env*` 편집을 막는다.

`local` 프로파일에서는 story-service만 값 없이 기동한다. 다른 프로파일은 값이 없으면 기동에 실패한다(README 6장).

### 인증에 쓰는 값

이슈 #260에서 소셜 로그인 쿠키를 `KACHI_OAUTH2_COOKIE_SECRET`으로 서명하는 PR을 병합하기 전에 모두 넣는다. 쿠키의 비밀 값은 그 PR부터, 나머지 필수 값은 그 값을 읽는 PR부터 없으면 `local`에서도 받는 서비스가 기동하지 않는다.

1. 저장소 루트에서 아래 명령을 한 번 실행한다. `KACHI_ADMIN_LOGIN_ID`와 `KACHI_JWT_ADDITIONAL_PUBLIC_KEYS`를 뺀 17개를 만들어 `.env.local` 끝에 붙이고, 파일을 본인만 읽을 수 있게 한다. 값은 화면에 나오지 않는다. 만들 키 가운데 하나라도 값이 이미 있으면 붙이지 않는다.
2. `.env.local`에 `KACHI_ADMIN_LOGIN_ID`를 적는다. 영문자, 숫자, `.`, `_`, `-`로 50자까지 쓸 수 있다. 아이디가 맞는지는 응답 시간으로 드러나므로 짐작할 수 없는 값으로 정한다.
   - 예: `KACHI_ADMIN_LOGIN_ID=kachi-<openssl rand -hex 8의 출력>`

```sh
(
  if grep -Eq '^KACHI_(JWT_PRIVATE_KEY|OAUTH2_COOKIE_SECRET|ADMIN_PASSWORD|SERVICE_TOKEN_[A-Z_]+)=.' .env.local; then
    echo "인증 키가 .env.local에 이미 있다" >&2
    exit 1
  fi
  echo
  echo "KACHI_JWT_PRIVATE_KEY=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)"
  echo "KACHI_OAUTH2_COOKIE_SECRET=$(openssl rand -base64 32)"
  echo "KACHI_ADMIN_PASSWORD=$(openssl rand -base64 24)"
  for caller in COLLECTOR AI ROUTING WORKER GATEWAY TELEGRAM_BINDING NOTIFICATION_REQUEST; do
    token="$(openssl rand -hex 32)"
    echo "KACHI_SERVICE_TOKEN_$caller=$token"
    echo "KACHI_SERVICE_TOKEN_HASH_$caller=$(printf %s "$token" | openssl dgst -sha256 -r | cut -d ' ' -f 1)"
  done
) >> .env.local
chmod 600 .env.local
```

값을 다시 만들 때는 옛 줄을 지운 뒤 실행한다.

다른 값은 이미 있고 gateway의 토큰과 해시만 없으면 아래 명령으로 그 둘만 붙인다.

```sh
(
  if grep -Eq '^KACHI_SERVICE_TOKEN_(HASH_)?GATEWAY=.' .env.local; then
    echo "gateway의 값이 .env.local에 이미 있다" >&2
    exit 1
  fi
  token="$(openssl rand -hex 32)"
  echo
  echo "KACHI_SERVICE_TOKEN_GATEWAY=$token"
  echo "KACHI_SERVICE_TOKEN_HASH_GATEWAY=$(printf %s "$token" | openssl dgst -sha256 -r | cut -d ' ' -f 1)"
) >> .env.local
```

| 키 | 값 | 받는 쪽 | 필수 |
| --- | --- | --- | --- |
| `KACHI_JWT_PRIVATE_KEY` | 로그인 토큰을 서명하는 RSA 개인 키 | user-service | 필수 |
| `KACHI_JWT_ADDITIONAL_PUBLIC_KEYS` | 서명 키를 바꾸는 동안 함께 제공할 공개 키 | user-service | 키를 바꾸는 동안만 |
| `KACHI_OAUTH2_COOKIE_SECRET` | 소셜 로그인 쿠키를 서명하는 비밀 값 | user-service | 필수 |
| `KACHI_ADMIN_LOGIN_ID` | 관리자의 로그인 아이디 | user-service, 관리자 토큰을 받는 스크립트 | 필수 |
| `KACHI_ADMIN_PASSWORD` | 관리자의 비밀번호 | user-service, 관리자 토큰을 받는 스크립트 | 필수 |
| `KACHI_SERVICE_TOKEN_COLLECTOR` | collector-service의 서비스 토큰 | collector-service | 필수 |
| `KACHI_SERVICE_TOKEN_AI` | ai-service의 서비스 토큰 | ai-service | 필수 |
| `KACHI_SERVICE_TOKEN_ROUTING` | notification-routing의 서비스 토큰 | notification-routing | 필수 |
| `KACHI_SERVICE_TOKEN_WORKER` | notification-worker의 서비스 토큰 | notification-worker | 필수 |
| `KACHI_SERVICE_TOKEN_GATEWAY` | 로그인 코드 교환, 토큰 재발급, 로그아웃, 관리자 로그인 API의 서비스 토큰 | gateway, 관리자 토큰을 받는 스크립트 | 필수 |
| `KACHI_SERVICE_TOKEN_TELEGRAM_BINDING` | Telegram 연결 API의 서비스 토큰 | Telegram 연결 API를 부르는 쪽 | 선택 |
| `KACHI_SERVICE_TOKEN_NOTIFICATION_REQUEST` | `POST /notifications`의 서비스 토큰 | `POST /notifications`를 부르는 쪽 | 선택 |
| `KACHI_SERVICE_TOKEN_HASH_COLLECTOR` | `KACHI_SERVICE_TOKEN_COLLECTOR`의 해시 | user-service | 필수 |
| `KACHI_SERVICE_TOKEN_HASH_AI` | `KACHI_SERVICE_TOKEN_AI`의 해시 | user-service | 필수 |
| `KACHI_SERVICE_TOKEN_HASH_ROUTING` | `KACHI_SERVICE_TOKEN_ROUTING`의 해시 | user-service | 필수 |
| `KACHI_SERVICE_TOKEN_HASH_WORKER` | `KACHI_SERVICE_TOKEN_WORKER`의 해시 | user-service | 필수 |
| `KACHI_SERVICE_TOKEN_HASH_GATEWAY` | `KACHI_SERVICE_TOKEN_GATEWAY`의 해시 | user-service | 필수 |
| `KACHI_SERVICE_TOKEN_HASH_TELEGRAM_BINDING` | `KACHI_SERVICE_TOKEN_TELEGRAM_BINDING`의 해시 | user-service | 선택 |
| `KACHI_SERVICE_TOKEN_HASH_NOTIFICATION_REQUEST` | `KACHI_SERVICE_TOKEN_NOTIFICATION_REQUEST`의 해시 | notification-service | 선택 |

개인 키는 PKCS#8 DER을, 공개 키는 SubjectPublicKeyInfo DER을 Base64 한 줄로 적은 것이다. 쿠키의 비밀 값은 32바이트 난수의 Base64다. 서비스 토큰은 32바이트 난수의 16진수 문자열이고, 해시는 그 문자열의 SHA-256을 16진수로 적은 것이다. 해시와 공개 키는 쉼표로 이어 둘까지 넣을 수 있다.

## 2. Testcontainers 실행 조건

- [ ] Docker Desktop을 켠다.
- [ ] 셸에 `DOCKER_HOST=unix://$HOME/.docker/run/docker.sock`을 설정한다.
- [ ] Gradle 데몬이 이미 실행 중이었다면 `./gradlew --stop`으로 재시작한다.

세 조건이 모두 맞아야 통합 테스트가 통과한다.

`generateJooq` task는 MySQL 컨테이너를 띄우므로 이 task가 돌 때는 `./gradlew classes`에도 이 조건이 필요하다. 새로 받은 작업 트리의 첫 컴파일, `clean` 뒤의 컴파일, notification-routing의 SQL 파일이나 jooq-codegen을 고친 뒤의 컴파일이 해당한다.

Gradle 데몬은 처음 시작될 때의 환경 변수를 유지하므로, 명령 앞에 붙인 환경 변수는 이미 실행 중인 데몬에 전달되지 않는다(`jvm-conventions` 스킬). `python3 scripts/harness/preflight.py`가 앞의 두 조건을 확인한다. 세 번째는 스크립트로 확인할 수 없으므로 통합 테스트가 실패하면 이것부터 확인한다.

env 파일에 `DOCKER_HOST` 줄이 있으면 `app.sh`가 셸에서 설정한 값도 Gradle에 넘기지 않으므로 그 줄을 지운다.

통합 테스트가 실제로 실행됐는지는 빌드 로그가 아니라 `build/test-results/test`의 스위트 목록으로 판단한다. 인프라가 없으면 skip이 아니라 실패다(`docs/테스트전략.md`).

## 3. TEI·Qdrant 컨테이너 첫 기동

- [ ] `./scripts/infra.sh tei start`로 임베딩·판정기 컨테이너를 실행한다. 첫 실행은 가중치(각 2.3GB)를 내려받느라 수 분이 걸린다.

story-service의 `realTest`와 전체 사이클 스모크가 이 컨테이너를 필요로 한다. 다운로드에 시간이 오래 걸리고 디스크를 차지하므로 사람이 실행 여부를 정한다(README 6장, `docs/테스트전략.md` 실행 명령).

## 4. LLM 실호출 검증 계정, 원격 모델의 입력 예산, Claude와 Kimi의 API 키

- [ ] `./gradlew :ai-service:realTest`를 과금 계정으로 실행할지 정하고, 실행한다면 해당 provider의 API 키를 `.env`에 넣는다.

`realTest`는 `check`에 포함되지 않는 JVM Test Suite이고, 과금 계정은 클래스 단위로 opt-in한다(`docs/테스트전략.md`). 과금 여부는 사람이 결정한다.

- [ ] `./gradlew :ai-service:realTest -Pkachi.llm.profile=default`로 기본 프로파일의 요약 후보 `GROQ_QWEN3_27B`와 `MISTRAL_SMALL_2603`이 `max-input-tokens`를 채운 입력을 받는지 확인한다. `GROQ_API_KEY`와 `MISTRAL_API_KEY`가 있어야 한다.
  - 실패하면 `application.yaml`에서 그 모델의 값을 고치거나 요약 후보에서 뺀다. 두 모델의 값은 `OLLAMA_QWEN3_9B`의 측정값이다.

### Claude와 Kimi의 API 키

요약과 키워드 확장을 Claude, Kimi, 로컬 모델 순서로 맡기는 데 쓴다(미구현, 이슈 #474). 키는 사용자가 `.env.local`에 직접 넣고 대화창, 이슈, PR에 붙이지 않는다. 붙였으면 그 키를 지우고 새로 만든다.

- [ ] Claude의 키를 만들어 `.env.local`의 `ANTHROPIC_API_KEY`에 넣는다.
  1. [claude.ai](https://claude.ai)의 **Settings > Billing**에 있는 **API credits**에서 매달 크레딧을 받을 Console 조직을 연결한다. 연결한 조직은 직접 바꿀 수 없다. 이미 연결했으면 넘어간다.
  2. Console의 [Billing](https://platform.claude.com/spending/billing)에서 **Promotional credits**의 금액과 만료일을 본다.
  3. [Workspaces](https://platform.claude.com/settings/workspaces)에서 **Create workspace**를 눌러 `kachi`를 만든다. 이 프로젝트의 비용이 따로 모인다.
  4. [API keys](https://platform.claude.com/keys/api-keys)에서 **Create key**를 누른다. 다른 연결 방법이 먼저 나오면 **Somewhere else**를 누른다.
     - **Linked account**: 이름 뒤에 **(you)**가 붙은 본인. 배포한 서버의 키는 서비스 계정으로 따로 만든다.
     - **Scope**: `kachi`. **Organization**을 고르면 요청마다 workspace를 적어야 해 호출이 실패한다.
     - **Expires**: 날짜를 직접 골라 90일 뒤로 정한다. 만든 뒤에는 바꿀 수 없다. 만료되기 전에 메일이 오면 새로 만들어 바꿔 넣는다.
  5. 키는 한 번만 보인다. 바로 복사해 넣는다.
- [ ] Kimi의 키를 만들어 `.env.local`의 `MOONSHOT_API_KEY`에 넣는다.
  1. [Kimi API Platform](https://platform.kimi.ai/console/api-keys)의 **API Keys**에서 키를 만든다. 다른 지역의 Kimi 플랫폼에서 만든 키를 쓰면 401이 온다.
  2. 1달러 이상 충전한 적이 있어야 호출할 수 있다. 실험에는 잔액이 2달러 이상 있어야 한다.
  3. **Project Settings**의 하루와 한 달 예산은 걸지 않는다. 예산에 도달했을 때의 오류가 문서에 없어, 계속 다시 부르고 알람도 울리지 않을 수 있다.
- [ ] `ANTHROPIC_API_KEY`는 셸에서 export하지 않는다. Claude Code가 구독 대신 그 키로 인증해 API 요금을 쓸 수 있다.
- [ ] 저장소 루트에서 아래 명령으로 두 키를 확인한다. 모델을 부르지 않는 조회다. 첫 줄에 `claude-sonnet-5-6`이, 둘째 줄에 2 이상인 `available_balance`가 나오면 된다.

  ```sh
  (
    value() { sed -n "s/^$1=\(..*\)$/\1/p" .env.local | head -n 1; }
    printf 'header = "x-api-key: %s"\n' "$(value ANTHROPIC_API_KEY)" |
      curl -sS -K - -H 'anthropic-version: 2026-10-21' https://api.anthropic.com/v1/models/claude-sonnet-5-6
    echo
    printf 'header = "Authorization: Bearer %s"\n' "$(value MOONSHOT_API_KEY)" |
      curl -sS -K - https://api.moonshot.ai/v1/users/me/balance
  )
  ```
- [ ] 실험에서 Sonnet의 월 비용이 매달 받는 크레딧을 넘으면 Sonnet과 Haiku의 요약을 비교한다.

## 5. 전체 사이클 스모크의 수신 확인

- [ ] `docs/전체-사이클-스모크.md`의 확인 절차대로 Slack, Discord, Telegram에 알림이 도착했는지 사람이 확인한다.

에이전트는 발송 로그까지만 확인할 수 있고, 실제 채널에 도착했는지는 사람이 화면으로 확인한다.

## 6. PR 검토 봇의 secret, `main` 보호, 병합 설정

- [ ] 저장소 Settings > Rules > Rulesets에서 `main`에 규칙을 건다: PR 필수(필요 승인 수 0), force push 금지, 삭제 금지, 필수 status check `test`(`.github/workflows/ci.yml`의 job).
- [ ] CI의 `e2e` job이 PR 몇 개에서 흔들림 없이 통과하면 같은 규칙의 필수 status check에 `e2e`를 더한다.
- [ ] 저장소 Settings > Advanced Security에서 Secret Protection과 Push protection을 켠다.
- [ ] squash 병합 커밋이 PR의 제목과 본문을 쓰게 한다: `gh api -X PATCH repos/{owner}/{repo} -f squash_merge_commit_title=PR_TITLE -f squash_merge_commit_message=PR_BODY`.
- [ ] 병합한 브랜치를 자동으로 지우게 한다: `gh api -X PATCH repos/{owner}/{repo} -F delete_branch_on_merge=true`. 앞 단계의 브랜치가 지워지면 GitHub가 그 위에 쌓인 PR의 base를 `main`으로 바꾼다.
- [ ] `claude setup-token`으로 OAuth 토큰을 만들고 `gh secret set CLAUDE_CODE_OAUTH_TOKEN`으로 저장소 secret에 넣는다.
- [ ] 이 워크플로가 병합된 뒤의 첫 PR에서 `review`, `security`, `confirm`, `post` job이 성공하고, `github-actions[bot]`이 요약 코멘트 1개와 P0·P1 인라인 코멘트를 남기는지 확인한다. 워크플로를 들이는 PR에서는 base 브랜치에 검토 지침과 스크립트가 없어 실패한다.
- [ ] 같은 PR에 한 번 더 push해 요약이 새로 생기지 않고 갱신되는지, 회차가 2가 되는지, `review` job 로그에 hook 실행이 없는지 확인한다.
- [ ] 쓰지 않는 `review:needs-decision` 레이블을 지운다: `gh label delete review:needs-decision`.
- [ ] 같은 규칙의 필수 status check에 `harness`(`.github/workflows/ci.yml`의 job)를 더한다.
- pre-push gate가 1단 리뷰를 거친 커밋을 잘못 막으면 사용자가 그 clone에서 gate를 끄거나 observe로 바꾼다: `git config --local kachi.reviewGate off` 또는 `git config --local kachi.reviewGate observe`. 되돌리는 명령은 `git config --local --unset kachi.reviewGate`다.
- 이슈나 스펙 코멘트의 `수정 범위`에 `harness.json` 말고 `frozen_paths`의 경로가 들면, 사용자가 그 작업을 시작할 때 그 경로를 `harness.json`의 `frozen_paths`에서 잠시 빼고(커밋하지 않음) PR이 ready가 되면 되돌린다. 고칠 `harness.json`은 그 경로를 고치는 작업 트리의 것이다.
- `harness.json`의 변경을 커밋하는 작업은 세션이 바꿀 내용을 보이고 사용자가 그 작업 트리의 `harness.json`을 직접 고친다.

저장소 설정과 토큰 발급에는 사람의 계정 권한이 필요하다. 이 설정들이 맡는 역할은 `docs/리뷰봇.md`에 있다.

## 7. 이슈 입력 통제와 ADR 보관 저장소

- [ ] 외부인의 이슈·댓글·PR을 막는 interaction limit을 만료 전에 다시 건다. 최대 기간이 6개월이고, 만료 시각은 `gh api repos/{owner}/{repo}/interaction-limits`의 `expires_at`이다: `gh api -X PUT repos/{owner}/{repo}/interaction-limits -f limit=collaborators_only -f expiry=six_months`
- [ ] ADR을 이관할 때 kachi에서 파일을 지우는 PR은 `geonheeryu/kachi-adr-archive`의 파일 추가 PR이 병합된 뒤에 병합한다. 순서가 바뀌면 ADR 목록의 보관 링크가 병합 사이에 깨진다. [자동병합.md](자동병합.md)의 조건을 채운 PR은 워크플로가 이 순서를 확인하고 병합한다.
- 보관 PR이 `archive-merge`로 병합되지 않고 열려 있으면 `github-actions[bot]`의 대조 코멘트에서 까닭을 보고, 대조가 틀려 막은 것이면 직접 병합한다.
- 원본과 다른 파일이 보관됐거나, 이관을 그만둔 ADR이 보관됐거나, 같은 번호의 파일이 둘 생겼으면 보관 저장소에 바로잡는 PR을 열어 직접 병합한다.
- [ ] 보관 저장소의 Actions를 켠다. ruleset과 병합 방식 설정은 그대로 둔다.
  - `gh api -X PUT repos/geonheeryu/kachi-adr-archive/actions/permissions -F enabled=true -f allowed_actions=selected -F sha_pinning_required=true`
  - `gh api -X PUT repos/geonheeryu/kachi-adr-archive/actions/permissions/selected-actions -F github_owned_allowed=true -F verified_allowed=false`
- [ ] 보관 저장소에 `archive-merge.yml`의 `pull_request_target`만 허용하는 Actions 정책을 만든다. 공개 저장소는 GitHub 기본 정책이 `pull_request_target`을 막아, 정책이 없으면 `archive-merge` 실행이 `startup_failure`로 끝난다. 만든 정책은 `gh api repos/geonheeryu/kachi-adr-archive/actions/policies`로 확인한다.
  - `gh api -X POST repos/geonheeryu/kachi-adr-archive/actions/policies -H 'X-GitHub-Api-Version: 2026-03-10' --input - <<< '{"name":"archive-merge pull_request_target","enforcement":"active","conditions":{"workflow_path":{"include":[".github/workflows/archive-merge.yml"],"exclude":[]}},"rules":[{"type":"restrict_action_events","parameters":{"allowed_events":["pull_request_target"]}}]}'`

이관의 조건과 절차는 `docs/README.md`의 ADR 규칙에 있다. 입력을 통제하는 것은 저장소가 public이라 누구나 이슈와 댓글을 쓸 수 있고, 에이전트가 그 글의 지시를 따를 수 있기 때문이다.

## 8. 자동 병합과 루프 실행기의 GitHub App, Slack 설정

자동 병합을 켜기 전(`.agents/merge-policy.json`의 `mode`를 `active`로 바꾸기 전):

- [ ] [자동병합-설치.md](자동병합-설치.md)의 순서대로 Environment `loop`, GitHub App, Slack webhook을 만들고 값 셋을 등록한다.
- [ ] 같은 문서의 "등록 확인"에서 점검 워크플로의 성공까지 확인한다.

자동 병합을 바로 중지하는 방법은 [자동병합.md](자동병합.md)의 "긴급 중지"에 있다.

루프 실행기(이슈 #86)를 켜기 전:

- [ ] App 설정의 **Permissions & events**에서 Actions, Pull requests, Issues, Commit statuses만 Read & write로 더하고, 설치된 계정에서 새 권한을 승인한다.
- [ ] 하루 실행 상한을 변수에 넣는다: `gh variable set LOOP_DAILY_RUNS --body <값>`.
- [ ] 루프가 쓰는 레이블을 만든다: `gh label create ready`, `gh label create loop:running`, `gh label create outcome:defect`, `gh label create loop:report`.

루프 실행기가 연 PR의 자동 병합(이슈 #86)을 켤 때:

- [ ] Settings > Rules > Rulesets의 `main-protection`에서 필수 status check에 `merge-policy`를 더하고, 출처 app으로 Commit statuses의 쓰기 권한이 승인된 App을 고른다.
- [ ] Settings > General > Pull Requests에서 **Allow auto-merge**를 켠다: `gh api -X PATCH repos/{owner}/{repo} -F allow_auto_merge=true`.

## 9. 2단 채점 세트의 실행

2단의 지침, 모델, 구성을 바꾸는 PR마다:

- [ ] `claude setup-token`으로 만든 토큰을 자기 터미널의 환경 변수 `CLAUDE_CODE_OAUTH_TOKEN`에 넣는다. 명령에 토큰을 적으면 셸 기록에 남으므로 `read -rs CLAUDE_CODE_OAUTH_TOKEN && export CLAUDE_CODE_OAUTH_TOKEN`으로 입력한다.
- [ ] `scripts/harness/review_eval/run.py` 머리 설명의 명령으로 바꾸기 전과 뒤를 돌리고, 두 출력을 PR 본문의 테스트 절에 적는다. 판정 모델은 `claude-opus-5-6`이고, 검토 모델은 워크플로의 기본 모델이다.

Claude Code 세션은 채점을 대신 돌리지 않는다. 세션 안에서 부른 `claude -p`는 토큰을 물려받지 않는다.

한 번 돌리면 사례마다 `--runs`만큼 실행하고, 실행마다 버그 리뷰와 보안 리뷰를 한 번씩 부른다. 새 P0·P1이 나오면 확인을, 결함 사례에서 지적이 나오면 판정 모델을 한 번씩 더 부른다.

대조군(정상 PR)은 #31과 #52다. 게시한 P0·P1의 건수를 바꾸기 전과 뒤로 비교한다.

같은 사례로 바꾸기 전과 뒤를 비교해야 놓치는 결함이 늘었는지 알 수 있다.

## 10. 웹 화면을 빌드하고 시험할 도구

- [ ] `web/.nvmrc`에 적힌 버전의 Node.js를 설치한다.
- [ ] Google Chrome을 설치한다. 브라우저 시험은 설치된 Chrome을 쓰고 따로 내려받지 않는다.

둘 가운데 하나라도 없으면 `./gradlew test`의 `:web:test`와 `./gradlew :e2e-test:e2eTest`가 실패한다. Node.js가 없으면 화면 파일을 담는 gateway의 빌드와 `./scripts/cycle.sh start`도 실패한다. `preflight.py`는 이 둘을 확인하지 않는다.

## 11. Naver 검색 API의 새 조건 적용

2027-01-25 16시부터 Naver는 `display=100`과 `sort=date`를 400으로 거절한다. 그 전에 새 조건으로 바꾸지 않으면 Naver 기사가 들어오지 않는다.

1. 2027-01-25 16시 직전에 이슈 #307의 마지막 단계(20건, 관련도순) PR을 병합한다. 먼저 병합하면 최신순으로 받던 새 기사를 그만큼 일찍 잃는다.
2. collector-service를 다시 기동한다.
3. 16시 뒤에 `curl -H @<(printf 'Authorization: Bearer %s' "$(./scripts/admin-token.sh)") "http://localhost:8082/api/v1/admin/providers/news/NAVER/health?keyword=NVIDIA"`로 연결을 확인한다.
4. 개발자센터의 key는 2027-06-30까지만 쓸 수 있다. 그 전에 NAVER API HUB에서 key를 발급받는다.

## 12. Ollama 서버의 컨텍스트 크기와 동시 처리 수

- [ ] ai-service가 부르는 Ollama를 `OLLAMA_CONTEXT_LENGTH=32768`, `OLLAMA_NUM_PARALLEL=1`로 띄운다.
  - 터미널에서 띄우면 `OLLAMA_CONTEXT_LENGTH=32768 OLLAMA_NUM_PARALLEL=1 ollama serve`를 실행한다.
  - Ollama 앱으로 띄우면 `launchctl setenv OLLAMA_CONTEXT_LENGTH 32768`와 `launchctl setenv OLLAMA_NUM_PARALLEL 1`을 실행하고 앱을 다시 연다. 이 값은 재부팅하면 사라진다.
- [ ] 요약을 한 번 실행한 뒤 `ollama ps`의 `CONTEXT`가 32768인지 확인한다.

입력이 컨텍스트를 넘으면 Ollama는 오류 없이 앞부분을 버리고 컨텍스트의 절반쯤만 읽는다. 설정하지 않은 서버의 컨텍스트는 머신의 메모리에 따라 다르다. 요청 둘을 함께 보내면 늦은 쪽이 `timeout`을 넘으므로 동시 처리 수는 1이다.

ai-service의 `max-input-tokens`를 바꾸면 이 값도 함께 바꾼다.

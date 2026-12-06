# 사람이 손으로 해야 하는 일

에이전트 세션은 이 저장소 안에서 명령을 실행하고 파일을 수정하는 일만 한다. 외부 서비스 콘솔, 비밀 값, 과금 계정, 컨테이너 기동 조건은 CLI만으로 처리할 수 없다. 이런 일이 생기면 세션은 사람을 기다리지 않고 여기에 기록한 뒤 다음 작업으로 넘어간다.

이 문서는 할 일 목록이다. 결정 이유와 절차는 각 항목이 가리키는 문서에 있다.

| 번호 | 일 | 성격 |
|---|---|---|
| 1 | `.env`·`.env.<profile>`의 실제 값 | 값이 바뀔 때마다 |
| 2 | Testcontainers 실행 조건 | 세션마다 |
| 3 | TEI·Qdrant 컨테이너 첫 기동 | 머신마다 한 번 |
| 4 | LLM 실호출 검증 계정 | 과금 계정을 쓸 때 |
| 5 | 전체 사이클 스모크의 수신 확인 | 사이클 구성이 바뀔 때 |
| 6 | PR 검토 봇의 secret, `main` 보호, 병합 설정 | 저장소마다 한 번 |

## 1. `.env`·`.env.<profile>`의 실제 값

- [ ] `.env.example`의 키 목록대로 실제 값을 넣는다. 키 목록은 `.env.example`이 기준이고, 읽는 순서는 루트 README 6장에 있다.
- [ ] `.env.local`에 필수 키 9개를 넣는다. 아래 표의 명령으로 값을 만든다.
- [ ] Slack에서 경보를 받을 채널의 incoming webhook을 발급받아 `GRAFANA_ALERT_SLACK_WEBHOOK_URL`에 넣는다. `KACHI_SUBSCRIBER_*`·`KACHI_ADMIN_*`로 알림을 받는 채널과 다른 채널을 쓴다. 같은 워크스페이스여도 URL은 채널마다 다르다.
- [ ] 필수 키를 처음 넣었거나 `MYSQL_*`·`GRAFANA_ADMIN_*`·`GRAFANA_SECRET_KEY` 값을 바꿨으면 `./scripts/infra.sh mysql reset`과 `./scripts/infra.sh observability reset`을 한 번 실행한다.
- [ ] `.env`·`.env.local`에서 `KACHI_COLLECTOR_SERVICE_BASE_URL` 줄을 지운다. ai-service는 collector-service를 호출하지 않아 이 키를 읽는 설정이 없다.
- [ ] `.env.local`에 키워드 알림을 받을 주소는 `KACHI_SUBSCRIBER_*`에, 관리자 알림용 Slack webhook은 `KACHI_ADMIN_SLACK_WEBHOOK_URL`에 넣는다. 두 키에 같은 주소를 넣으면 요약 알림과 격리 알림이 한 채널로 섞인다.

필수 키를 뺀 값은 외부 서비스 계정에서 발급받는다. OAuth 클라이언트(Google, Kakao), 뉴스 provider(Naver, Finnhub), LLM provider(OpenRouter, Groq, Together, Cerebras, Mistral), 알림 채널(Slack·Discord 웹훅, Telegram 봇 토큰과 chat id)이 해당한다. 에이전트는 `.env.example`과 `scripts/`만 작성하고 실제 값은 넣지 않는다(`AGENTS.md` 작업 방식). 전역 훅이 `.env*` 편집을 막는다.

필수 키는 기본값이 없다. 값이 없으면 컨테이너는 변수 이름을 stderr에 쓰고 종료하고, 서비스는 기동에 실패한다. 서비스 쪽에서 `KACHI_JWT_SECRET`과 `KACHI_USER_BINDING_KEY`는 모든 프로파일이 읽고, `MYSQL_PASSWORD`와 `REDIS_PASSWORD`는 `local` 프로파일이 읽는다.

| 키 | 읽는 곳 | 값을 만드는 명령 |
|---|---|---|
| `MYSQL_PASSWORD` | MySQL 컨테이너, user-service | `openssl rand -base64 32` |
| `MYSQL_ROOT_PASSWORD` | MySQL 컨테이너 | `openssl rand -base64 32` |
| `REDIS_PASSWORD` | Redis 컨테이너, user-service, notification-service, notification-worker | `openssl rand -base64 32` |
| `GRAFANA_ADMIN_USER` | Grafana 컨테이너 | 없음. 로그인에 쓸 계정 이름을 정한다 |
| `GRAFANA_ADMIN_PASSWORD` | Grafana 컨테이너 | `openssl rand -base64 32` |
| `GRAFANA_SECRET_KEY` | Grafana 컨테이너 | `openssl rand -base64 32` |
| `GRAFANA_ALERT_SLACK_WEBHOOK_URL` | Grafana 컨테이너 | 없음. Slack에서 경보 채널의 incoming webhook을 발급받는다 |
| `KACHI_JWT_SECRET` | user-service | `openssl rand -base64 32`. base64로 표기한 32바이트 이상이어야 한다 |
| `KACHI_USER_BINDING_KEY` | user-service | `openssl rand -base64 32`. base64로 표기한 정확히 32바이트여야 한다 |

MySQL과 Grafana는 첫 초기화 때의 비밀번호를 volume에 남겨, env의 값을 바꿔도 기존 volume에는 적용되지 않는다. Grafana는 volume의 contact point 주소를 `GRAFANA_SECRET_KEY`로 암호화해, 키를 넣거나 바꾸면 기존 volume을 복호화하지 못한다. `reset`은 두 컨테이너와 데이터 volume을 지우고, 다음 `start`가 새 값으로 초기화한다. Redis는 비밀번호를 volume에 저장하지 않아 컨테이너를 다시 띄우면 새 값이 적용된다. 결정 이유는 ADR 005에 있다.

`KACHI_USER_BINDING_KEY`를 바꾸면 기존 채널 바인딩 주소의 암호문을 복호화할 수 없다.

서비스 없이 `./scripts/infra.sh observability start`만 실행하면 서비스 job 7개의 "scrape 대상 down" 경보가 2분 뒤 `GRAFANA_ALERT_SLACK_WEBHOOK_URL`의 채널로 가고, 서비스를 띄우거나 observability stack을 내릴 때까지 4시간마다 반복된다. 경보 규칙은 ADR 019에 있다.

## 2. Testcontainers 실행 조건

- [ ] Docker Desktop을 켠다.
- [ ] `DOCKER_HOST=unix://$HOME/.docker/run/docker.sock`을 설정한다.
- [ ] Gradle 데몬이 이미 실행 중이었다면 `./gradlew --stop`으로 재시작한다.

세 조건이 모두 맞아야 통합 테스트가 통과한다. Gradle 데몬은 처음 시작될 때의 환경 변수를 유지하므로, 명령 앞에 붙인 환경 변수는 이미 실행 중인 데몬에 전달되지 않는다(`jvm-conventions` 스킬). `python3 scripts/harness/preflight.py`가 앞의 두 조건을 확인한다. 세 번째는 스크립트로 확인할 수 없으므로 통합 테스트가 실패하면 이것부터 확인한다.

통합 테스트가 실제로 실행됐는지는 빌드 로그가 아니라 `build/test-results/test`의 스위트 목록으로 판단한다. 인프라가 없으면 skip이 아니라 실패다(`docs/테스트전략.md`).

## 3. TEI·Qdrant 컨테이너 첫 기동

- [ ] `./scripts/infra.sh tei start`로 임베딩·판정기 컨테이너를 실행한다. 첫 실행은 가중치(각 2.3GB)를 내려받느라 수 분이 걸린다.

story-service의 `realTest`와 전체 사이클 스모크가 이 컨테이너를 필요로 한다. 다운로드에 시간이 오래 걸리고 디스크를 차지하므로 사람이 실행 여부를 정한다(README 6장, `docs/테스트전략.md` 실행 명령).

## 4. LLM 실호출 검증 계정

- [ ] `./gradlew :ai-service:realTest`를 과금 계정으로 실행할지 정하고, 실행한다면 해당 provider의 API 키를 `.env`에 넣는다.

`realTest`는 `check`에 포함되지 않는 JVM Test Suite이고, 과금 계정은 클래스 단위로 opt-in한다(`docs/테스트전략.md`). 과금 여부는 사람이 결정한다.

## 5. 전체 사이클 스모크의 수신 확인

- [ ] `docs/전체-사이클-스모크.md`의 확인 절차대로 Slack, Discord, Telegram에 알림이 도착했는지 사람이 확인한다.

에이전트는 발송 로그까지만 확인할 수 있고, 실제 채널에 도착했는지는 사람이 화면으로 확인한다.

## 6. PR 검토 봇의 secret, `main` 보호, 병합 설정

- [ ] 저장소 Settings > Rules > Rulesets에서 `main`에 규칙을 건다: PR 필수(필요 승인 수 0), force push 금지, 삭제 금지, 필수 status check `test`(`.github/workflows/ci.yml`의 job).
- [ ] CI의 `e2e` job이 PR 몇 개에서 흔들림 없이 통과하면 같은 규칙의 필수 status check에 `e2e`를 더한다.
- [ ] 저장소 Settings > Advanced Security에서 Secret Protection과 Push protection을 켠다.
- [ ] squash 병합 커밋이 PR의 제목과 본문을 쓰게 한다: `gh api -X PATCH repos/{owner}/{repo} -f squash_merge_commit_title=PR_TITLE -f squash_merge_commit_message=PR_BODY`.
- [ ] `claude setup-token`으로 OAuth 토큰을 만들고 `gh secret set CLAUDE_CODE_OAUTH_TOKEN`으로 저장소 secret에 넣는다.
- [ ] 이 워크플로가 병합된 뒤의 첫 PR에서 `review` job과 `post` job이 성공하고, `github-actions[bot]`이 요약 코멘트 1개와 P0·P1 인라인 코멘트를 남기는지 확인한다. 워크플로를 들이는 PR에서는 base 브랜치에 검토 지침과 스크립트가 없어 실패한다.
- [ ] 같은 PR에 한 번 더 push해 요약이 새로 생기지 않고 갱신되는지, 회차가 2가 되는지, `review` job 로그에 hook 실행이 없는지 확인한다.

저장소 설정과 토큰 발급에는 사람의 계정 권한이 필요하다. 이 설정들이 맡는 역할은 ADR 037에 있다.

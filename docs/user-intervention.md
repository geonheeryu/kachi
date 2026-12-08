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
- [ ] `.env`·`.env.local`에서 `KACHI_COLLECTOR_SERVICE_BASE_URL` 줄을 지운다. ai-service는 collector-service를 호출하지 않아 이 키를 읽는 설정이 없다.

값은 모두 외부 서비스 계정에서 발급받는다. OAuth 클라이언트(Google, Kakao), 뉴스 provider(Naver, Finnhub), LLM provider(OpenRouter, Groq, Together, Cerebras, Mistral), 알림 채널(Slack·Discord 웹훅, Telegram 봇 토큰과 chat id), JWT secret과 바인딩 키가 해당한다. 에이전트는 `.env.example`과 `scripts/`만 작성하고 실제 값은 넣지 않는다(`AGENTS.md` 작업 방식). 전역 훅이 `.env*` 편집을 막는다.

`local` 프로파일은 값이 없어도 기동한다. 다른 프로파일은 값이 없으면 기동에 실패한다(README 6장).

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

- [ ] 저장소 Settings > Rules > Rulesets에서 `main`에 규칙을 건다: PR 필수(필요 승인 수 0), force push 금지, 삭제 금지, 필수 status check `test`와 `harness`(`.github/workflows/ci.yml`의 job). `harness`는 경로 필터 없이 모든 PR에서 돈다.
- [ ] CI의 `e2e` job이 PR 몇 개에서 흔들림 없이 통과하면 같은 규칙의 필수 status check에 `e2e`를 더한다.
- [ ] 저장소 Settings > Advanced Security에서 Secret Protection과 Push protection을 켠다.
- [ ] squash 병합 커밋이 PR의 제목과 본문을 쓰게 한다: `gh api -X PATCH repos/{owner}/{repo} -f squash_merge_commit_title=PR_TITLE -f squash_merge_commit_message=PR_BODY`.
- [ ] `claude setup-token`으로 OAuth 토큰을 만들고 `gh secret set CLAUDE_CODE_OAUTH_TOKEN`으로 저장소 secret에 넣는다.
- [ ] 이 워크플로가 병합된 뒤의 첫 PR에서 `review` job과 `post` job이 성공하고, `github-actions[bot]`이 요약 코멘트 1개와 P0·P1 인라인 코멘트를 남기는지 확인한다. 워크플로를 들이는 PR에서는 base 브랜치에 검토 지침과 스크립트가 없어 실패한다.
- [ ] 같은 PR에 한 번 더 push해 요약이 새로 생기지 않고 갱신되는지, 회차가 2가 되는지, `review` job 로그에 hook 실행이 없는지 확인한다.

- [ ] 위험 등급 레이블 다섯 개를 만든다. `post` job은 레이블을 만들지 않고 더하고 빼기만 한다. 레이블 API 문서(https://docs.github.com/en/rest/issues/labels)에는 없는 레이블을 더할 때 만드는지가 적혀 있지 않다.
  - `gh label create risk:low --color 0e8a16 --description "모든 파일이 문서 허용 목록 안"`
  - `gh label create risk:medium --color fbca04 --description "규칙 기본값"`
  - `gh label create risk:high --color d93f0b --description "계약·발행·인증·의존성·검사 약화·빌드 도구"`
  - `gh label create risk:review-guard --color 5319e7 --description "리뷰 기준·차단 장치·CI, 사람이 전 파일을 읽는다"`
  - `gh label create review:needs-decision --color b60205 --description "사람이 정할 것이 있다"`
- [ ] `post` job의 레이블 쓰기 권한은 `pull-requests: write`다. 근거: "Work with pull requests. For example, `pull-requests: write` permits an action to add a label to a pull request." (https://docs.github.com/en/actions/writing-workflows/workflow-syntax-for-github-actions, 2026-12-08 확인). 첫 PR에서 레이블 쓰기가 403이면 이 권한 판단이 틀린 것이다.
- [ ] 위험 등급(ADR 041)을 들이는 PR은 기본 브랜치에 `.agents/pr-risk-rules.json`과 새 스크립트가 없어 pr-review 실행이 실패하거나 요약을 갱신하지 않는다. 그 PR은 draft인 채 두고 사람이 전 파일을 읽는다. 병합 뒤 첫 PR이 실제 동작 확인이다.
- [ ] 병합 뒤 첫 PR에서 확인한다: `risk:` 레이블 하나가 붙는지, 다음 push에서 등급이 바뀌면 레이블이 교체되는지, `review:needs-decision`과 요약의 "결정 필요" 사유, 판정 줄의 범위·등급. 검토되지 않은 새 push에서 `review` job을 취소하거나 실패시키면 `post`가 범위 `미완료` 요약을 쓰는지. 병합 때 열려 있던 PR 가운데 상태 주석에 `reviewed_sha`가 없는 PR은 회차 1부터 다시 시작하고, 옛 인라인 코멘트의 지적 번호(`R1-n`)가 새 번호와 겹친다.
- [ ] 워크플로나 훅을 고치는 작업은 사람이 `harness.json`의 `frozen_paths`에서 해당 경로를 뺀 뒤 시작하고, 작업 끝에 되돌린다. 작성 세션은 `frozen_paths`에서 경로를 빼지 않는다.

저장소 설정과 토큰 발급에는 사람의 계정 권한이 필요하다. 이 설정들이 맡는 역할은 ADR 037에 있다.

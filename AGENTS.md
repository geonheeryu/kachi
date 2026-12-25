# AGENTS.md - kachi

뉴스 수집, story 조립, AI 요약, 알림 라우팅·발송, 사용자·구독을 각각 맡는 서비스와 계약 모듈로 이루어진 Kotlin·Spring 멀티모듈 백엔드다. 모듈 목록은 `settings.gradle.kts`, 문서 지도는 `docs/README.md`에 있다. 이 파일에는 `docs/`에 있는 내용을 적지 않는다.

## 빌드·테스트

- 모듈 하나만 테스트하려면 `./gradlew :<module>:test`를 실행한다.
- 통합 테스트는 Docker Desktop이 켜져 있어야 한다.
- Testcontainers 실행 조건은 `docs/user-intervention.md` 2번에 있다.
- `python3 scripts/harness/preflight.py`가 Java 21, Docker, `DOCKER_HOST`를 확인한다.
- 검증 명령은 `harness.json`의 `verify`에 정의한다.
- `python3 scripts/harness/verify.py fast|arch`가 그 명령을 실행한다.

## 구조 규칙

- 계층과 배치 규칙은 각 서비스 모듈의 `src/test/.../architecture/ArchitectureTest.kt`(ArchUnit)가 검사한다.
- 아직 규칙을 어기고 있는 곳은 `@ArchIgnore(reason)`으로 표시한다.
- 패키지를 새로 만들거나 옮길 때는 `docs/패키지구조.md`를 먼저 읽는다.
- 발송 경로는 수신자, 채널, 주소, 내용만 입력으로 받는다. 관리자 분기 같은 특수 처리를 넣지 않는다.
- 수신자를 나타내는 용어는 `recipientId`, `channel`, `address` 셋이다. 합성어와 리터럴 `admin`을 쓰지 않는다.

## 작업 방식

- 브랜치를 만들거나 쌓을 때는 `docs/브랜치전략.md`를 먼저 읽는다.
- `scripts/`와 `.env.example`은 에이전트가 작성한다. `.env`와 `.env.local`의 실제 값은 사용자가 넣는다.
- 사람이 해야 하는 일이 생기면 `docs/user-intervention.md`에 적고 다음 작업으로 넘어간다.
- 진행 중인 내용은 `prompt.md`, 끝난 내용은 `HISTORY.md`에 적는다. 둘 다 커밋하지 않는다. 기존 `DESIGN-*.md`는 그대로 둔다.
- 변경의 스펙은 GitHub 이슈와 부모 이슈의 스펙 코멘트에 적는다(규격은 `prompts/issue-create.md`).
- 실험은 `experiments/<이름>/`에 README(전제, 방법, 판정), 다시 돌리는 데 필요한 소스와 입력, README가 판정 근거로 가리키는 집계 결과만 커밋한다. 실험의 스크립트가 입력으로 읽는 원본 출력은 입력에 든다.
- 실험의 원본 출력 가운데 커밋하지 않는 것은 저장소 밖 `$HOME/.local/state/experiments/<이름>/`에만 쓴다. 저장소 안의 gitignore된 경로에도 쓰지 않는다.
- `main` 병합은 사용자만 한다. `main`에 직접 push하지 않는다.
- 기능 브랜치의 커밋, push, draft PR 생성, ready 전환과 draft로 되돌림, PR 코멘트, PR 본문 갱신, PR의 base 변경, 쌓은 PR의 묶음 등록과 해제, rebase한 기능 브랜치의 강제 push(훅이 허용하는 한 경우), `pr-review` 워크플로 재실행은 `pr-review` 스킬의 흐름 안에서 승인 없이 한다. 그 밖의 커밋과 push는 사용자가 허락한 뒤에 한다.
- 러너 세션은 커밋하지 않고 러너가 대신 커밋한다.

## 하네스

- 이 저장소는 감독 모드(`harness.json`의 `mode: supervised`)라 러너를 쓰지 않는다.
- PR이 둘 이상인 일은 `docs/SDD.md`의 흐름을 따른다. 그 순서는 `plan-and-build` 스킬이 밟는다.
- 리뷰, PR 생성, 검토 봇과의 왕복은 `pr-review` 스킬을 따른다. 등급과 소명 규칙은 `.agents/code-review-guideline.md`(kachi 규칙)와 `.agents/pr-review-common.md`(범용 결함)에 있다.
- ADR 초안, 부모 이슈, 단계 스펙에는 `tech-critic-lead`(판단 기준은 `.agents/tech-critic-beliefs.md`)의 판정문을 붙인다. 판정은 참고 의견이다. ADR과 부모 이슈는 사용자가 정하고, 확정된 목표 안의 단계 스펙은 세션이 정한다.

## 스킬

- 프로젝트 고유 문서 규칙은 `WRITING.md`를 따른다.

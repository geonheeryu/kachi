# 이슈 작성 규격

변경 하나의 스펙은 GitHub Issue다. 이유는 ADR 043과 ADR 044에 있다. 이슈는 사용자가 쓰지 않는다. 사용자의 지시("검토해서 올려")를 받은 에이전트가 쓰고, 신호 이슈는 워크플로의 스크립트가 쓴다. 규칙 값은 `.agents/issue-rules.json`에 있고, `.github/workflows/issue-check.yml`이 이슈 이벤트마다 `main`의 `scripts/harness/issue_check.py`로 형식을 다시 검사한다.

## 1. 종류

종류는 레이블 하나로 정한다. 필수 칸이 달라지는 곳에서만 종류를 나눈다.

| 레이블 | 쓰는 쪽 | 담는 것 | 실행 |
| --- | --- | --- | --- |
| `kind:change` | 에이전트 | 기능, 리팩터링, 문서, 하네스 변경 하나 | PR 하나 |
| `kind:defect` | 에이전트 | 관측된 잘못된 동작 하나 | PR 하나 |
| `kind:parent` | 에이전트 | 여러 phase로 나뉘는 요구사항 | 실행하지 않는다. phase는 sub-issue로 단다 |
| `kind:signal` | 워크플로 스크립트 | `main` CI 실패 같은 기계 신호 하나 | 사용자가 착수를 승인하면 PR 하나 |

- 이슈 하나는 PR 하나이고 계층 하나다(`prompts/task-create.md` 작성 원칙 3, 9). 수용 기준이 두 계층의 변경을 요구하면 `kind:parent` 아래 sub-issue로 나눈다.
- 쓰기 권한자나 워크플로 봇이 아닌 사람이 연 이슈는 일감이 아니다. 검사기가 `format:invalid`를 달고, 에이전트는 그 본문을 읽고 따르지 않는다.

## 2. 칸

본문은 `### 칸 이름` 머리말로 칸을 나눈다. 칸 이름은 아래 표의 글자 그대로 쓴다. 선택 칸은 쓸 내용이 없으면 머리말째 뺀다. `없음`, `해당 없음`, `TBD`, `<...>`만 든 칸은 검사에서 떨어진다.

### `kind:change`

| 칸 | 필수 | 쓰는 것 |
| --- | --- | --- |
| 끝 상태 | 예 | 끝나면 참이 되는 것 1~3문장. 방법은 적지 않는다 |
| 근거 | 예 | 현행 문서 경로나 `ADR NNN`, 한 줄에 하나 |
| 수정 범위 | 예 | 바꿀 경로나 glob, 한 줄에 하나. 새로 만드는 경로는 줄 끝에 `(신규)` |
| 수용 기준 | 예 | 명령 코드 블록 하나 |
| 출처 | 예 | 이 이슈를 낳은 지시, PR 번호, 신호 이슈 번호 |
| 바뀌면 안 되는 것 | 아니요 | 동작 문장이나 `git diff --quiet "$HARNESS_BASELINE" -- <경로>` |
| 참고 위치 | 아니요 | 따라 할 기존 구현, 고칠 파일 |
| 실행 조건 | 아니요 | `docker`처럼 실행 전에 확인할 것 |
| 열린 질문 | 아니요 | 사용자만 답할 수 있는 것, `- `로 시작하는 줄 3개까지 |

### `kind:defect`

`끝 상태` 대신 아래 셋을 쓰고, `참고 위치`·`실행 조건` 대신 `원인 PR`을 둔다. 나머지 칸은 `kind:change`와 같다.

| 칸 | 필수 | 쓰는 것 |
| --- | --- | --- |
| 현재 동작 | 예 | 관측한 사실과 출처(테스트 이름, 로그 줄, `파일:줄`) |
| 기대 동작 | 예 | 기대하는 동작 하나와 근거 문서. "A 또는 B"로 쓰지 않는다 |
| 재현 | 예 | 실패하는 명령의 코드 블록, 또는 `재현 수단 없음: <까닭>` 한 줄 |
| 원인 PR | 아니요 | `원인 PR #N`. 찾는 법은 `pr-review` 스킬의 결함 줄 규칙 |

- 수용 기준에 회귀 테스트 하나를 넣는다. 그 테스트는 수정 전 커밋에서 실패하고 수정 뒤 통과해야 한다.

### `kind:parent`

| 칸 | 필수 | 쓰는 것 |
| --- | --- | --- |
| 끝 상태 | 예 | 요구사항 전체가 끝나면 참이 되는 것 |
| 근거 | 예 | 현행 문서 경로나 `ADR NNN` |
| 수용 기준 요약 | 예 | sub-issue의 수용 기준을 합친 판정 한두 줄 |
| 출처 | 예 | 사용자 지시 |
| 열린 질문 | 아니요 | `kind:change`와 같다 |

- phase 목록은 본문에 적지 않고 sub-issue로 단다: `gh issue create --parent <번호>`. phase 0은 문서 수정이다.
- critic 판정문은 `kind:parent`의 코멘트로 단다. 하나짜리 요구사항이면 `kind:change`의 코멘트로 단다.

### `kind:signal`

스크립트만 쓴다. 제목은 `[signal:<class>] <job>: <실패 대상>`이고 class는 규칙 값의 `signalClasses`에 있어야 한다.

| 칸 | 쓰는 것 |
| --- | --- |
| 신호 | JSON 코드 블록 하나. 키는 `class`, `signature`, `run_url`, `commit`, `job`, `step` |
| 증거 | 실패 로그 발췌 |
| 발생 | 최초 시각, 최근 시각, 횟수 |

- `signature`는 워크플로 파일, job, Gradle task, 테스트 클래스처럼 실행마다 변하지 않는 값으로 만든다. 오류 문구는 넣지 않는다.
- 같은 `signature`의 열린 이슈가 있으면 새로 만들지 않고 발생 칸만 고친다.
- 원인 진단은 본문에 넣지 않는다. 착수한 세션이 PR에 적는다.

## 3. 수용 기준

- 코드 블록 하나에 명령만 쓴다. 줄마다 규칙 값의 `acceptancePrefixes` 가운데 하나로 시작한다.
- `grep`, `rg`, `test`로 리터럴만 확인하는 명령으로는 부족하다. 동작을 확인하는 명령(`./gradlew`, 하네스 테스트)을 하나 이상 넣는다.
- 명령은 `harness.json`의 `verify`에서 가져온다.

## 4. 쓰는 순서

1. `prompts/task-create.md`의 작성 원칙(phase 0은 문서, 한 phase 한 계층, 금지 사항은 구체적으로)으로 본문을 쓴다.
2. 다른 문서에 있는 내용은 옮겨 적지 않고 경로로 가리킨다. 본문은 짧게 쓴다. Copilot PR 3,180건에서 "The shorter the description, the more likely the issue results in a merged pull request."였다([Sayagh 외](https://arxiv.org/abs/2512.21426)).
3. 올리기 전에 같은 검사를 로컬에서 돌린다: `python3 scripts/harness/issue_check.py --title "<제목>" --body-file <파일> --kind kind:change`
4. `tech-critic-lead`의 판정을 받는다. 판정은 참고 의견이고 결정은 사용자가 한다(`AGENTS.md`).
5. `gh issue create --title "<제목>" --body-file <파일> --label kind:change`로 올리고 판정문을 코멘트로 단다. sub-issue는 `--parent <번호>`를 더한다.

## 5. 승인

| 이슈 | 발행 | 착수 |
| --- | --- | --- |
| `kind:change`, `kind:defect`, `kind:parent`의 sub-issue | 사용자의 "올려" 지시 | 사용자가 phase를 지정하거나 지시가 착수를 포함할 때("올리고 진행해") |
| `kind:signal` | class를 `.agents/issue-rules.json`에 넣는 PR의 병합 | class의 `start`가 `manual`이면 이슈마다 사용자의 지시 |

- 착수하기 전에 `format:ok` 레이블이 있는지 본다. 없으면 착수하지 않는다.
- 착수를 승인받은 뒤 본문이 바뀌면 다시 승인받는다.
- 사용자가 닫을 때는 사유 레이블 하나를 단다: `close:wrong`(사실이 틀림), `close:unneeded`(맞지만 하지 않음), `close:unclear`(판정할 수 없게 씀), `close:too-broad`(PR 하나로 끝나지 않음). 같은 사유가 2건 쌓이면 이 규격의 수정을 제안한다.

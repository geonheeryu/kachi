# 스펙을 저장소 파일로 관리 (#502)

## 배경

단계의 스펙이 이슈 코멘트에 있어 PR diff로 검토할 수 없고, 변경 이력이 git에 남지 않는다. ADR은 구현이 끝날 때까지 저장소에 쌓여 현행 문서와 구분하기 어렵다.

## 목표

- 스펙을 PR로 검토하고 확정한다.
- 이 저장소에는 현행 문서와 진행 중인 작업의 기록만 둔다.
- 루프 실행기(#86)를 도입할 때 이미 작성한 스펙을 수정하지 않는다.

## 현재 동작

- 단계의 스펙은 부모 이슈의 코멘트로 작성한다. 단계 PR의 본문에 코멘트 URL을 적고 `spec-check`가 대조한다.
- 부모 이슈의 단계와 스펙은 단계 제목으로 연결한다.
- 제품 구조의 의사결정은 `docs/decisions/`에 ADR로 작성하고, 모두 구현되면 보관 저장소로 옮긴다.
- 이관 PR은 `adr-archive` 조건을 충족하면 자동 병합된다. ADR 파일만 삭제할 수 있다.
- `docs/decisions/`에 ADR 32건이 있고 20건에 미구현 표시가 있다.

## 변경 사항

- 새로 시작하는 부모는 `specs/<부모 이슈 번호>-<영문 이름>/`에 `plan.md`와 `decisions.md`를 작성한다.
  - 예: 부모 이슈가 #512이면 `specs/512-resend-limit/`을 만든다.
- `spec-check`는 단계 번호로 `plan.md`의 상세를 찾아 수정 범위를 대조한다.
  - 예: 단계 PR이 수정 범위 밖의 파일을 변경하면 실패하고 해당 경로를 출력한다.
  - 예: 단계 PR에서 수정 범위를 넓혀도 base 브랜치의 수정 범위를 기준으로 실패한다.
- `main`의 스펙이 변경되면 해당 부모의 열린 단계 PR을 다시 검사한다.
  - 예: S3의 수정 범위가 변경되면 열려 있는 S3 PR의 `spec-check`를 재실행한다.
- 부모가 닫힌 스펙 폴더를 보관 저장소로 옮기는 PR은 자동 병합된다.
  - 예: 보관 저장소에 같은 내용이 없으면 병합하지 않는다.
- ADR은 새로 작성하지 않는다.
  - 예: 저장 방식을 변경하는 결정은 해당 작업의 `decisions.md`에 적는다.

## 목표가 아닌 것

- `docs/`와 모듈 README의 구성은 변경하지 않는다.
- 이미 구현된 기능의 스펙은 작성하지 않는다.
- 단계 PR이 있는 부모는 스펙 코멘트와 ADR로 마무리한다. 그동안 `spec-check`는 두 방식을 모두 지원한다.
- 단계 PR이 없는 부모의 ADR은 해당 부모를 시작하는 PR에서 `decisions.md`로 옮긴다.
- 구현이 끝난 ADR은 `docs/README.md`의 이관 절차로 옮긴다.
- 스펙 코멘트를 읽는 코드와 ADR 검사는 제거하지 않는다. 스펙 코멘트와 ADR을 쓰는 부모가 모두 닫힌 뒤 제거하도록 S5에서 이슈를 만든다.
- 루프 실행기는 #86에서 구현한다.
- 끝난 실험(`experiments/`의 폴더)의 보관은 다루지 않는다.

## 단계

| 번호 | 단계 | 목표 |
| --- | --- | --- |
| S1 | 문서: 스펙 작성 규격 | 작성 규격과 전환 계획을 `main`에 반영한다 |
| S2 | 하네스: 스펙 파일 대조 | `spec-check`가 `plan.md`로 단계 PR을 대조한다 |
| S3 | 하네스: 스펙 폴더 보관 대조와 자동 병합 | 보관 저장소의 사본과 일치하는 정리 PR을 자동 병합한다 |
| S4 | 하네스: 보관하지 않은 스펙 폴더 알림 | 부모가 닫힌 뒤 남아 있는 폴더를 알린다 |
| S5 | 문서: 절차 전환과 #86 설계 반영 | 병합 이후 시작하는 부모에 새 방식을 적용한다 |

- `main`의 `spec-check`는 스펙 파일을 읽지 않으므로 S1과 S2는 부모 이슈에 스펙 코멘트도 작성한다.
- S3에서 보관 저장소의 검사도 변경해야 하면 해당 저장소에도 PR을 만든다.
- S5에서 절차 결정의 이유와 검토한 대안을 `docs/SDD.md`에 반영한다.
- S5에서 `decisions.md`의 루프 설계를 #86 본문에 반영하고, 하위 이슈를 만드는 단계를 제거한다.
- S5 이후 처음 시작하는 제품 작업으로 리허설을 진행한다. 단계마다 새 세션에 부모 이슈 번호만 전달하고 질문 없이 완료하게 한 뒤, 중단된 원인을 작성 규격에 반영한다.

### S1. 문서: 스펙 작성 규격

- 선행 단계: 없음
- 수정 범위:
  - `specs/README.md`
  - `specs/502-spec-files/plan.md`
  - `specs/502-spec-files/decisions.md`
  - `scripts/doc-paths.json`
- 완료 조건:

  ```sh
  python3 scripts/harness/check_docs.py
  test -f specs/README.md
  test -f specs/502-spec-files/plan.md
  test -f specs/502-spec-files/decisions.md
  ```

### S2. 하네스: 스펙 파일 대조

- 선행 단계: S1
- 수정 범위:
  - `scripts/harness/spec_check.py`
  - `scripts/harness/spec_recheck.py`
  - `scripts/harness/issue_check.py`
  - `scripts/harness/check_docs.py`
  - `scripts/harness/tests/**`
  - `.agents/issue-rules.json`
  - `.agents/pr-risk-rules.json`
  - `.github/workflows/spec-check.yml`
  - `.github/workflows/spec-recheck.yml`
- 완료 조건:

  ```sh
  cd scripts/harness/tests && PYTHONPATH=.. python3 -m unittest -q
  ```

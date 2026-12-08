# GitHub 리뷰 객체 실험

CI 검토 봇의 상태를 GitHub 기본 객체(봇 리뷰, 리뷰 스레드, 판정 답글, check run)에 둘 수 있는지 확인한다. 설계 비교는 `tasks/29-review-risk-tier/consensus/state-store-r1.md`, `state-store-r2.md`에 있고, 이 실험은 그 비교가 확인하지 못한 전제를 실제 GitHub에서 확인한다.

## 확인할 전제

| 번호 | 전제 | 단계 |
| --- | --- | --- |
| P1 | 워크플로 토큰(`pull-requests: write`)으로 pending 리뷰를 만들고 제출한다 | 1 |
| P2 | 같은 신원의 pending 리뷰가 열려 있으면 두 번째 pending을 만들지 못한다 | 1, 2 |
| P3 | pending 리뷰에 줄 스레드와 파일 스레드를 담는다. 파일 종류(수정, 삭제, patch 없는 rename, 바이너리)와 hunk 밖 줄, PR 밖 파일의 결과 | 1 |
| P4 | 기존 스레드에 리뷰 없이 답글을 달고, pending 리뷰에 담아 답글을 단다 | 1 |
| P5 | pending 리뷰를 지우면 담은 스레드와 답글이 사라진다 | 1 |
| P6 | 호출 한 번(`addPullRequestReview`의 `threads`, `event`)으로 리뷰와 줄 스레드를 함께 제출한다 | 1 |
| P7 | 스레드 100개를 넘으면 `reviewThreads`를 커서로 넘겨 읽는다 | 1 |
| P8 | `resolveReviewThread`가 `pull-requests: write`만으로 되는지, `contents: write`가 필요한지 | 1 |
| P9 | 코멘트 길이 상한의 단위가 글자인지 바이트인지 | 1 |
| P10 | `checks: write` 토큰으로 만든 check run의 신원, 필수 check와 같은 이름(`test`)으로 만들 수 있는지 | 1 |
| P11 | 실행이 죽어 남은 pending 리뷰가 다음 실행을 막는지, 지우고 다시 만들 수 있는지 | 2 |
| P12 | push로 줄이 바뀐 뒤 outdated 스레드의 모양과, 거기에 답글을 다는지 | 2 |
| P13 | force push 뒤 스레드와 리뷰가 남고 답글이 되는지 | 3 |
| P14 | 다른 계정이 봇의 코멘트를 고치면 `editor`, `lastEditedAt`이 남는지, 지우면 무엇이 남는지 | 2 전 |
| P15 | 사람의 답글이 `pull_request_review_comment` 워크플로를 일으키는지 | 2 전 |
| P16 | 병합된 PR의 head 브랜치가 지워진 뒤에도 스레드와 리뷰를 읽는지 | 읽기 |

## 방법

- 기준 브랜치 `exp/review-objects-base`에 `fixtures/`를 두고, 실험 브랜치 `exp/review-objects`에서 고친다.
  - `anchor.txt`: 10~12, 40번 줄 수정
  - `deleted.txt`: 삭제
  - `renamed-src.txt` -> `renamed-dst.txt`: 내용 변경 없는 이름 변경
  - `binary.bin`: 바이너리 변경
  - `many.txt`: 120줄 추가
- 실험 브랜치에서 기준 브랜치로 draft PR을 연다. 워크플로 `workflow.yml`(실험 브랜치의 `.github/workflows/review-objects-experiment.yml`과 같은 파일)은 PR 본문을 고칠 때(`edited`) 본문의 `exp-phase: N` 단계를 실행한다.
- 단계마다 `scripts/run.sh`가 호출 하나의 응답 본문, stderr, 종료 코드를 `raw/`의 파일 하나로 남긴다. 실패한 호출도 결과다.
- 단계 2 전에 실험 브랜치에 push해 `anchor.txt` 10~12번 줄을 다시 바꾸고, 단계 3 전에 force push한다.
- P14, P15는 저장소 소유자 계정으로 로컬에서 실행하고 명령과 응답을 `raw/local-*.json`에 남긴다.

## 결과

실험 뒤 채운다.

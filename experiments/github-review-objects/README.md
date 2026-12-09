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
| P16 | 병합된 PR의 head 브랜치가 지워진 뒤에도 요약 코멘트, 스레드, 답글, 리뷰를 읽는지 | 5 |

## 방법

- 기준 브랜치 `exp/review-objects-base`에 `fixtures/`를 두고, 실험 브랜치 `exp/review-objects`에서 고친다.
  - `anchor.txt`: 10~12, 40번 줄 수정
  - `deleted.txt`: 삭제
  - `renamed-src.txt` -> `renamed-dst.txt`: 내용 변경 없는 이름 변경
  - `binary.bin`: 바이너리 변경
  - `many.txt`: 120줄 추가
- 실험 브랜치에서 기준 브랜치로 draft PR을 연다. 워크플로 `workflow.yml`(실험 브랜치의 `.github/workflows/review-objects-experiment.yml`과 같은 파일)은 PR 본문을 고칠 때(`edited`) 본문의 `exp-phase: N` 단계를 실행한다.
- 단계마다 `scripts/run.sh`가 호출 하나의 응답 본문, stderr, 종료 코드를 파일 하나로 남기고, 워크플로가 그 파일들을 실행의 artifact로 올린다. 실패한 호출도 결과다. 원본 응답은 저장소에 두지 않는다.
- 단계 2 전에 실험 브랜치에 push해 `anchor.txt` 10~12번 줄을 다시 바꾸고, 단계 3 전에 force push한다. force push는 단계 2의 head `4d8ea272`와 그 뒤 커밋을 하나로 합쳐 이력을 다시 쓴다.
- P14, P15는 저장소 소유자 계정으로 로컬에서 실행한다.
- P16은 PR을 하나 더 연다. 실험 브랜치에서 딴 `exp/p16-head`를 head로, `exp/review-objects-base`에서 딴 `exp/p16-base`를 base로 둔다. 단계 5로 요약 코멘트, 리뷰와 줄 스레드, 판정 답글을 만들고, PR을 `exp/p16-base`로 병합하고 `exp/p16-head`를 지운 뒤, 소유자 계정으로 `run.sh read 5`를 실행해 `pr_review_ledger.py`와 같은 경로로 읽는다.

## 실행 기록

| 단계 | 워크플로 실행 | head |
| --- | --- | --- |
| 1 | 48094137291 | `68418c08` |
| 소유자 계정(P14, P15) | 로컬 | `68418c08` |
| 4 | 48094735567 | `a538671d` |
| 2 | 48096547893 | `4d8ea272` |
| 3 | 48211312087 | `4ef4f58d` |
| 5 | 48238036171 | `6aafc61c`(PR #34) |
| 병합 뒤 조회(P16) | 로컬 | `6aafc61c`(PR #34, 병합 커밋 `91dfa89d`) |

- 단계 4는 단계 1의 P7, P9, P11 준비가 secondary rate limit에 걸려 하지 못해 더한 단계다.
- PR #34는 `--delete-branch`를 주고 병합했지만 원격 `exp/p16-head`가 남아, `git push origin --delete`로 지운 뒤 다시 읽었다.
- PR #34에도 `pr-review` 워크플로가 돌아 같은 신원으로 요약 코멘트 하나, 지적 스레드 하나(`[P1] R1-1`), 본문 없는 리뷰 2개를 남겼다. 이것도 브랜치를 지운 뒤 함께 읽혔다.
- 이 PR에도 저장소의 `pr-review` 워크플로가 돌아 같은 `github-actions` 신원으로 지적 2건(`[P1] R1-1`, `R1-2`)과 본문 없는 리뷰 2개를 남겼다. 결과의 리뷰 수에는 이것이 섞여 있다.

## 결과

| 번호 | 판정 | 관찰 |
| --- | --- | --- |
| P1 | 성립 | `pull-requests: write` 워크플로 토큰으로 pending 리뷰를 만들고 `submitPullRequestReview`로 제출했다. 제출된 리뷰의 `commit.oid`는 만들 때 준 head다 |
| P2 | 성립 | 두 번째 pending은 `UNPROCESSABLE` "User can only have one pending review per pull request" |
| P3 | 일부 성립 | 파일 스레드는 수정, 삭제, patch 없는 rename, 바이너리 파일에 모두 달렸다. hunk 밖 줄과 PR 밖 파일은 오류 없이 `thread: null`을 돌려준다 |
| P4 | 성립 | 리뷰 없이 단 답글은 본문 없는 `COMMENTED` 리뷰 하나를 새로 만든다. pending에 담은 답글은 제출 전까지 그 리뷰에 속한다 |
| P5 | 성립 | pending을 지우면 담은 스레드와 답글이 사라진다. 지운 직후 봇 토큰의 조회에는 남아 있었고, 소유자 계정의 다음 조회에는 없었다 |
| P6 | 성립 | `addPullRequestReview`에 `event: COMMENT`와 `threads`를 주면 호출 한 번으로 리뷰와 줄 스레드가 생긴다 |
| P7 | 성립, 단 호출 오류와 결과가 어긋남 | 스레드 105개를 한 번에 만들면 스레드마다 "was submitted too quickly"로 실패하고, 그 뒤 몇 분 동안 코멘트 생성이 secondary rate limit으로 막혔다. 30개씩 70초 간격으로 네 번 만들 때는 호출이 `RESOURCE_LIMITS_EXCEEDED`나 HTTP 502를 돌려줬지만 리뷰 4개와 스레드 120개가 모두 생겼다. `reviewThreads`는 127개를 `first: 100`과 커서로 두 쪽에 읽었다 |
| P8 | 성립 | `pull-requests: write`만으로는 `resolveReviewThread`가 `FORBIDDEN` "Resource not accessible by integration". `contents: write`를 더한 job에서는 resolve와 unresolve가 되고 `resolvedBy`는 `github-actions[bot]`이다 |
| P9 | 성립 | 일반 코멘트 상한은 UTF-8 262,144바이트다. ASCII 262,144자와 한글 87,381자(262,143바이트)는 되고, ASCII 262,145자와 한글 87,382자(262,146바이트)는 422다. 오류 문구는 "maximum is 65536 characters"라고 적는다 |
| P10 | 성립 | `checks: write` 워크플로 토큰으로 이름이 `test`인 check run을 `success`로 만들었다. app은 `github-actions`(id 15368)로, ruleset이 필수 check `test`에 지정한 `integration_id`와 같다. 같은 커밋에 `test`가 두 개 생겼다 |
| P11 | 성립 | 남은 pending 때문에 다음 실행의 pending 생성이 P2와 같은 오류로 막힌다. 남은 pending을 찾아 지우면 다시 만들 수 있다 |
| P12 | 성립 | 줄이 바뀐 줄 스레드는 `isOutdated: true`, `line: null`, `originalLine` 유지다. 봇 토큰으로 outdated 스레드에 답글이 달린다. 이번 push가 건드리지 않은 삭제 파일의 파일 스레드도 `isOutdated: true`가 됐다 |
| P13 | 성립 | `4d8ea272`, `72320aef`를 `ebc512cb` 하나로 합쳐 force push한 뒤에도 스레드 127개와 리뷰 11개가 그대로 남았다. 단계 2 리뷰의 `commit.oid`는 브랜치에서 빠진 `4d8ea272`를 계속 가리키고, 그 커밋은 API로 조회된다. 줄 스레드 `[EXP] line-in-hunk`는 outdated 상태로 남고 봇 토큰으로 답글이 달린다 |
| P14 | 성립 | 소유자 계정이 봇의 리뷰 코멘트를 고치면 `lastEditedAt`과 `editor`(소유자)가 남는다. 지우면 스레드가 통째로 없어지고, PR 타임라인에 `comment_deleted` 이벤트가 남는다 |
| P15 | 성립 | 소유자 계정의 답글은 `pull_request_review_comment` 워크플로를 일으킨다. 워크플로 토큰으로 단 답글은 일으키지 않았다 |
| P16 | 성립 | PR #34를 `exp/p16-base`로 병합하고 `exp/p16-head`를 지운 뒤(브랜치 조회 404 "Branch not found") 소유자 계정으로 읽었다. `pulls/34`는 `merged: true`와 `head.ref`, `head.sha`를 그대로 돌려준다. 숨은 상태 JSON이 든 요약 코멘트, 줄 스레드와 판정 답글 `[해결됨] <sha>`, 리뷰와 그 `commit.oid`가 모두 읽힌다 |

## 설계 판단에 쓰는 사실

- 봇의 쓰기 호출은 오류 응답을 실패로 볼 수 없다. P7에서 오류를 돌려준 호출의 리뷰와 스레드가 모두 생겼으므로, 쓰기 뒤에는 결과를 다시 읽어 확인해야 한다.
- 스레드를 대량으로 한 번에 만들면 secondary rate limit에 걸리고 그 뒤의 쓰기까지 막힌다(P7). 회차당 새 스레드 수와 호출 간격이 설계 값이 된다.
- 봇의 줄 앵커가 diff 밖이면 오류 없이 스레드가 생기지 않는다(P3). 응답의 `thread`가 `null`인지 확인해야 한다.
- 봇이 resolve하려면 `contents: write`가 필요하다(P8). ADR 037의 "쓰기 권한은 `post` job의 `pull-requests: write` 하나"를 유지하면 봇은 resolve하지 못한다.
- 같은 신원의 pending은 하나뿐이고, 죽은 실행이 남긴 pending은 다음 실행을 막는다(P2, P11). 저장소의 `pr-review` 워크플로도 같은 `github-actions` 신원으로 리뷰와 스레드를 남긴다.
- `checks: write`를 가진 워크플로는 필수 check `test`와 이름과 app이 같은 run을 만든다(P10). check run을 판정 출력으로 쓰려면 이름만이 아니라 신원(전용 App)으로 구별해야 한다.
- force push 뒤에도 리뷰의 `commit.oid`는 브랜치에서 빠진 커밋을 가리킨 채 남는다(P13). 리뷰의 커밋으로 회차와 검토 범위를 정할 때는 그 커밋이 지금 head의 조상인지 확인해야 한다.
- 병합하고 head 브랜치를 지워도 요약 코멘트, 스레드, 판정 답글, 리뷰가 남는다(P16). `pr_review_ledger.py`는 병합 뒤에도 이 객체들에서 상태를 읽을 수 있다.
- 소유자 계정은 봇 글을 고치고 지울 수 있다. 고치면 `editor`가 남고, 지우면 스레드는 사라지고 타임라인 이벤트만 남는다(P14).
- 일반 코멘트 상한은 262,144바이트다(P9). 지금 `pr_review.py`의 `SUMMARY_LIMIT = 60000`은 글자 수 기준이다.

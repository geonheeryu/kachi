#!/usr/bin/env bash
# GitHub 리뷰 객체(pending 리뷰, 스레드, 답글, resolve, check run)를 워크플로 토큰으로 다루는 실험.
# 사용: run.sh <job> <phase>. job은 write | resolve | checks | read, phase는 1 | 2 | 3 | 4 | 5.
# 입력 환경 변수: GH_TOKEN, REPO(owner/name), PR(번호), HEAD_SHA, OUT(결과 디렉터리). read는 HEAD_REF(head 브랜치 이름)도 받는다.
set -uo pipefail

job="$1"
phase="$2"
owner="${REPO%%/*}"
name="${REPO##*/}"
fix="experiments/github-review-objects/fixtures"
mkdir -p "$OUT"

# 호출 하나의 응답 본문, 종료 코드, stderr를 남긴다. 실패도 결과로 기록한다.
record() {
  local label="$1"
  shift
  local file="$OUT/p${phase}-${job}-${label}.json"
  "$@" >"$file" 2>"$file.err"
  echo "$?" >"$file.exit"
  echo "== ${label} exit=$(cat "$file.exit")"
  cat "$file" "$file.err"
  echo
}

gql() {
  gh api graphql "$@"
}

pr_id() {
  gql -f query='query($o:String!,$r:String!,$n:Int!){repository(owner:$o,name:$r){pullRequest(number:$n){id}}}' \
    -f o="$owner" -f r="$name" -F n="$PR" --jq '.data.repository.pullRequest.id'
}

new_pending() {
  gql -f query='mutation($p:ID!,$c:GitObjectID!){addPullRequestReview(input:{pullRequestId:$p,commitOID:$c}){pullRequestReview{id databaseId state}}}' \
    -f p="$PRID" -f c="$HEAD_SHA"
}

add_thread() {
  # add_thread <review id> <path> <subjectType> <line 또는 빈 값> <body>
  local args=(-f r="$1" -f path="$2" -f t="$3" -f b="$5")
  if [ -n "$4" ]; then
    gql -f query='mutation($r:ID!,$path:String!,$t:PullRequestReviewThreadSubjectType!,$l:Int!,$b:String!){addPullRequestReviewThread(input:{pullRequestReviewId:$r,path:$path,subjectType:$t,line:$l,side:RIGHT,body:$b}){thread{id path line subjectType}}}' \
      "${args[@]}" -F l="$4"
  else
    gql -f query='mutation($r:ID!,$path:String!,$t:PullRequestReviewThreadSubjectType!,$b:String!){addPullRequestReviewThread(input:{pullRequestReviewId:$r,path:$path,subjectType:$t,body:$b}){thread{id path line subjectType}}}' \
      "${args[@]}"
  fi
}

submit() {
  gql -f query='mutation($r:ID!,$b:String!){submitPullRequestReview(input:{pullRequestReviewId:$r,event:COMMENT,body:$b}){pullRequestReview{id databaseId state commit{oid}}}}' \
    -f r="$1" -f b="$2"
}

reply() {
  # reply <thread id> <body> [pending review id]
  if [ -n "${3:-}" ]; then
    gql -f query='mutation($t:ID!,$b:String!,$r:ID!){addPullRequestReviewThreadReply(input:{pullRequestReviewThreadId:$t,body:$b,pullRequestReviewId:$r}){comment{id databaseId}}}' \
      -f t="$1" -f b="$2" -f r="$3"
  else
    gql -f query='mutation($t:ID!,$b:String!){addPullRequestReviewThreadReply(input:{pullRequestReviewThreadId:$t,body:$b}){comment{id databaseId}}}' \
      -f t="$1" -f b="$2"
  fi
}

delete_review() {
  gql -f query='mutation($r:ID!){deletePullRequestReview(input:{pullRequestReviewId:$r}){pullRequestReview{id state}}}' -f r="$1"
}

threads_page() {
  # threads_page [cursor]
  local q='query($o:String!,$r:String!,$n:Int!,$a:String){repository(owner:$o,name:$r){pullRequest(number:$n){reviewThreads(first:100,after:$a){totalCount pageInfo{hasNextPage endCursor} nodes{id isResolved isOutdated path line originalLine subjectType resolvedBy{login} comments(first:20){nodes{databaseId author{login} body lastEditedAt editor{login} pullRequestReview{databaseId state}}}}}}}}'
  if [ -n "${1:-}" ]; then
    gql -f query="$q" -f o="$owner" -f r="$name" -F n="$PR" -f a="$1"
  else
    gql -f query="$q" -f o="$owner" -f r="$name" -F n="$PR"
  fi
}

reviews() {
  gql -f query='query($o:String!,$r:String!,$n:Int!){repository(owner:$o,name:$r){pullRequest(number:$n){reviews(first:100){totalCount nodes{databaseId id state author{login} commit{oid} body lastEditedAt editor{login}}} pending:reviews(first:10,states:[PENDING]){totalCount nodes{id databaseId author{login}}}}}}' \
    -f o="$owner" -f r="$name" -F n="$PR"
}

thread_id_by_body() {
  # 지정한 본문 머리로 시작하는 첫 스레드 id
  threads_page | jq -r --arg h "$1" '[.data.repository.pullRequest.reviewThreads.nodes[] | select(.comments.nodes[0].body | startswith($h))][0].id'
}

PRID="$(pr_id)"
echo "PR node id: $PRID, head: $HEAD_SHA"

if [ "$job" = "write" ] && [ "$phase" = "1" ]; then
  # 1. pending 리뷰를 만들고, 같은 신원의 두 번째 pending이 막히는지 본다.
  record pending-1 new_pending
  R1="$(jq -r '.data.addPullRequestReview.pullRequestReview.id' "$OUT/p1-write-pending-1.json")"
  record pending-2-while-1-open new_pending

  # 2. pending 리뷰에 줄·파일 스레드를 단다. 파일 종류별, hunk 밖 줄, PR 밖 파일.
  record thread-line-in-hunk add_thread "$R1" "$fix/anchor.txt" LINE 11 "[EXP] line-in-hunk"
  record thread-line-out-of-hunk add_thread "$R1" "$fix/anchor.txt" LINE 30 "[EXP] line-out-of-hunk"
  record thread-file-modified add_thread "$R1" "$fix/anchor.txt" FILE "" "[EXP] file-modified"
  record thread-file-deleted add_thread "$R1" "$fix/deleted.txt" FILE "" "[EXP] file-deleted"
  record thread-file-renamed-no-patch add_thread "$R1" "$fix/renamed-dst.txt" FILE "" "[EXP] file-renamed-no-patch"
  record thread-file-binary add_thread "$R1" "$fix/binary.bin" FILE "" "[EXP] file-binary"
  record thread-file-not-in-pr add_thread "$R1" "README.md" FILE "" "[EXP] file-not-in-pr"

  # 3. 제출 전 pending이 이 토큰의 조회에 보이는지 본다.
  record reviews-before-submit reviews

  # 4. 제출한다.
  record submit-1 submit "$R1" "[EXP] round 1 header"

  # 5. 호출 한 번으로 리뷰와 줄 스레드를 함께 제출한다(대체 설계 5-1).
  record single-call-review gql -f query='mutation($p:ID!,$c:GitObjectID!,$path:String!){addPullRequestReview(input:{pullRequestId:$p,commitOID:$c,event:COMMENT,body:"[EXP] single-call header",threads:[{path:$path,line:12,side:RIGHT,body:"[EXP] single-call line thread"}]}){pullRequestReview{id databaseId state}}}' \
    -f p="$PRID" -f c="$HEAD_SHA" -f path="$fix/anchor.txt"

  # 6. 리뷰 없이 답글, pending 리뷰에 담은 답글.
  T1="$(thread_id_by_body "[EXP] line-in-hunk")"
  echo "thread line-in-hunk: $T1"
  record reply-standalone reply "$T1" "[EXP] standalone reply"
  record pending-3 new_pending
  R3="$(jq -r '.data.addPullRequestReview.pullRequestReview.id' "$OUT/p1-write-pending-3.json")"
  record reply-in-pending reply "$T1" "[EXP] reply in pending" "$R3"
  record thread-in-pending-to-delete add_thread "$R3" "$fix/anchor.txt" FILE "" "[EXP] thread in deleted pending"

  # 7. pending 리뷰를 지우면 담은 답글과 스레드가 사라지는지 본다.
  record delete-pending-3 delete_review "$R3"
  record threads-after-delete threads_page

  # 8. 많은 줄 스레드를 호출 한 번으로 제출한다(105개, 페이지네이션 확인용).
  threads_json="$(python3 -c "
import json
print(json.dumps([{'path':'$fix/many.txt','line':i,'side':'RIGHT','body':f'[EXP] many {i}'} for i in range(1,106)]))
")"
  record many-threads-single-call gql --input - <<EOF
{"query":"mutation(\$p:ID!,\$c:GitObjectID!,\$t:[DraftPullRequestReviewThread]){addPullRequestReview(input:{pullRequestId:\$p,commitOID:\$c,event:COMMENT,body:\"[EXP] many threads header\",threads:\$t}){pullRequestReview{id databaseId state}}}","variables":{"p":"$PRID","c":"$HEAD_SHA","t":$threads_json}}
EOF
  record threads-page-1 threads_page
  CURSOR="$(jq -r '.data.repository.pullRequest.reviewThreads.pageInfo.endCursor' "$OUT/p1-write-threads-page-1.json")"
  record threads-page-2 threads_page "$CURSOR"

  # 9. pull-requests: write만으로 resolve가 되는지 본다.
  record resolve-with-pr-write gql -f query='mutation($t:ID!){resolveReviewThread(input:{threadId:$t}){thread{id isResolved resolvedBy{login}}}}' -f t="$T1"

  # 10. 코멘트 길이 상한의 단위(글자, 바이트)를 본다.
  python3 -c "open('$OUT/a65536.txt','w').write('a'*65536)"
  python3 -c "open('$OUT/a65537.txt','w').write('a'*65537)"
  python3 -c "open('$OUT/ko65536.txt','w').write('가'*65536)"
  python3 -c "open('$OUT/ko65537.txt','w').write('가'*65537)"
  for f in a65536 a65537 ko65536 ko65537; do
    record "comment-$f" gh api "repos/$REPO/issues/$PR/comments" -F "body=@$OUT/$f.txt" --jq '{id, len: (.body|length)}'
  done

  # 11. 실행이 죽은 경우를 흉내 내 pending 리뷰를 남긴다. 2단계에서 다음 실행이 막히는지 본다.
  record pending-left-open new_pending
  R4="$(jq -r '.data.addPullRequestReview.pullRequestReview.id' "$OUT/p1-write-pending-left-open.json")"
  record thread-in-left-pending add_thread "$R4" "$fix/anchor.txt" FILE "" "[EXP] thread in left pending"
  record reviews-final reviews
fi

if [ "$job" = "resolve" ] && [ "$phase" = "1" ]; then
  # contents: write를 더한 job에서 resolve와 unresolve.
  T1="$(thread_id_by_body "[EXP] file-modified")"
  record resolve-with-contents-write gql -f query='mutation($t:ID!){resolveReviewThread(input:{threadId:$t}){thread{id isResolved resolvedBy{login}}}}' -f t="$T1"
  record unresolve-with-contents-write gql -f query='mutation($t:ID!){unresolveReviewThread(input:{threadId:$t}){thread{id isResolved}}}' -f t="$T1"
fi

if [ "$job" = "checks" ] && [ "$phase" = "1" ]; then
  # checks: write로 만든 check run의 신원과, 필수 check와 같은 이름(test)을 만들 수 있는지 본다.
  record check-run-own-name gh api "repos/$REPO/check-runs" -f name=review-objects-exp -f head_sha="$HEAD_SHA" -f status=completed -f conclusion=neutral \
    -f 'output[title]=exp' -f 'output[summary]=exp'
  record check-run-name-test gh api "repos/$REPO/check-runs" -f name=test -f head_sha="$HEAD_SHA" -f status=completed -f conclusion=success \
    -f 'output[title]=exp impersonation' -f 'output[summary]=exp'
  record check-runs-named-test gh api "repos/$REPO/commits/$HEAD_SHA/check-runs?check_name=test" --jq '[.check_runs[] | {id, name, conclusion, app: .app.slug, app_id: .app.id, suite: .check_suite.id}]'
  record check-runs-all gh api "repos/$REPO/commits/$HEAD_SHA/check-runs" --jq '[.check_runs[] | {id, name, conclusion, app: .app.slug, suite: .check_suite.id}]'
fi

if [ "$job" = "write" ] && [ "$phase" = "4" ]; then
  # 단계 1에서 secondary rate limit으로 하지 못한 시험을 간격을 두고 다시 한다.
  # 1. 호출 한 번에 줄 스레드 30개(회차당 새 지적 상한과 같은 수). 네 번, 호출 사이 70초.
  for batch in 0 1 2 3; do
    start=$((batch * 30 + 1))
    threads_json="$(python3 -c "
import json
print(json.dumps([{'path':'$fix/many.txt','line':i,'side':'RIGHT','body':f'[EXP] many {i}'} for i in range($start, min($start + 30, 121))]))
")"
    record "threads-30-batch-$batch" gql --input - <<EOF
{"query":"mutation(\$p:ID!,\$c:GitObjectID!,\$t:[DraftPullRequestReviewThread]){addPullRequestReview(input:{pullRequestId:\$p,commitOID:\$c,event:COMMENT,body:\"[EXP] batch $batch header\",threads:\$t}){pullRequestReview{id databaseId state}}}","variables":{"p":"$PRID","c":"$HEAD_SHA","t":$threads_json}}
EOF
    sleep 70
  done
  record threads-page-1 threads_page
  CURSOR="$(jq -r '.data.repository.pullRequest.reviewThreads.pageInfo.endCursor' "$OUT/p4-write-threads-page-1.json")"
  record threads-page-2 threads_page "$CURSOR"

  # 2. 코멘트 길이 상한의 단위. 호출 사이 20초.
  sleep 60
  for f in a65536 a65537 ko65536 ko65537; do
    python3 -c "
n = int('$f'.lstrip('ako'))
ch = 'a' if '$f'.startswith('a') else '가'
open('$OUT/$f.txt', 'w').write(ch * n)
"
    record "comment-$f" gh api "repos/$REPO/issues/$PR/comments" -F "body=@$OUT/$f.txt" --jq '{id, len: (.body|length)}'
    sleep 20
  done

  # 3. 실행이 죽은 경우를 흉내 내 pending 리뷰를 남긴다. 단계 2에서 다음 실행이 막히는지 본다.
  record pending-left-open new_pending
  R4="$(jq -r '.data.addPullRequestReview.pullRequestReview.id' "$OUT/p4-write-pending-left-open.json")"
  record thread-in-left-pending add_thread "$R4" "$fix/anchor.txt" FILE "" "[EXP] thread in left pending"
  record reviews-final reviews
fi

if [ "$job" = "write" ] && [ "$phase" = "2" ]; then
  # 남은 pending이 다음 실행을 막는지, 지우고 다시 만들 수 있는지.
  record reviews-at-start reviews
  record pending-while-left new_pending
  LEFT="$(jq -r '.data.repository.pullRequest.pending.nodes[0].id' "$OUT/p2-write-reviews-at-start.json")"
  record delete-left-pending delete_review "$LEFT"
  record pending-after-cleanup new_pending
  R5="$(jq -r '.data.addPullRequestReview.pullRequestReview.id' "$OUT/p2-write-pending-after-cleanup.json")"
  # 코멘트 길이 상한을 더 큰 값에서 본다. 호출 사이 20초.
  for spec in a:262144 a:262145 ko:87381 ko:87382 a:1048577; do
    ch="${spec%%:*}"
    n="${spec##*:}"
    python3 -c "open('$OUT/c.txt', 'w').write(('a' if '$ch' == 'a' else '가') * $n)"
    record "comment-$ch$n" gh api "repos/$REPO/issues/$PR/comments" -F "body=@$OUT/c.txt" --jq '{id, len: (.body|length)}'
    sleep 20
  done
  # push로 줄이 바뀐 뒤 outdated 스레드의 모양과 답글.
  record threads-after-push threads_page
  T1="$(thread_id_by_body "[EXP] line-in-hunk")"
  record reply-to-outdated reply "$T1" "[EXP] reply to outdated thread"
  record submit-2 submit "$R5" "[EXP] round 2 header"
  record reviews-final reviews
fi

if [ "$job" = "write" ] && [ "$phase" = "3" ]; then
  # force push 뒤 스레드와 리뷰가 남는지, 답글이 되는지.
  record threads-after-force-push threads_page
  record reviews-after-force-push reviews
  T1="$(thread_id_by_body "[EXP] line-in-hunk")"
  record reply-after-force-push reply "$T1" "[EXP] reply after force push"
fi

if [ "$job" = "write" ] && [ "$phase" = "5" ]; then
  # P16 대상. 병합하고 head 브랜치를 지운 뒤 읽을 요약 코멘트, 리뷰와 줄 스레드, 판정 답글을 만든다.
  record summary-comment gh api "repos/$REPO/issues/$PR/comments" -f body='[EXP] p16 summary <!-- pr-review-state {"round":1} -->'
  record review-with-thread gql -f query='mutation($p:ID!,$c:GitObjectID!,$path:String!){addPullRequestReview(input:{pullRequestId:$p,commitOID:$c,event:COMMENT,body:"[EXP] p16 review",threads:[{path:$path,line:11,side:RIGHT,body:"[EXP] p16 line thread"}]}){pullRequestReview{id databaseId state}}}' \
    -f p="$PRID" -f c="$HEAD_SHA" -f path="$fix/anchor.txt"
  T1="$(thread_id_by_body "[EXP] p16 line thread")"
  record verdict-reply reply "$T1" "[EXP] [해결됨] $HEAD_SHA"
  record threads-before-merge threads_page
  record reviews-before-merge reviews
fi

if [ "$job" = "read" ] && [ "$phase" = "5" ]; then
  # P16. 병합하고 head 브랜치를 지운 뒤 pr_review_ledger.py와 같은 경로로 읽는다.
  record pull gh api "repos/$REPO/pulls/$PR"
  record head-branch gh api "repos/$REPO/branches/$HEAD_REF"
  record issue-comments gh api "repos/$REPO/issues/$PR/comments" --paginate
  record threads-after-delete threads_page
  record reviews-after-delete reviews
fi

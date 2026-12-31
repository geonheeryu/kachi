#!/bin/bash
# 열다섯 번의 출력을 하나로 모음. 인자는 출력이 있는 폴더
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
jq -n \
  --argjson index "$(jq -s -f "$here/summarize.jq" "$1"/search-[1-3].json)" \
  --argjson reason "$(jq -s -f "$here/summarize.jq" "$1"/reason-[1-3].json)" \
  --argjson planCache "$(jq -s -L "$here" -f "$here/summarize-plan-cache.jq" "$1"/plan-cache-[1-3].json)" \
  --argjson nextPage "$(jq -s -L "$here" -f "$here/summarize-next-page.jq" "$1"/next-page-[1-3].json)" \
  --argjson nextPagePlan "$(jq -s -L "$here" -f "$here/summarize-next-page-plan.jq" "$1"/next-page-plan-[1-3].json)" \
  '{
    index: $index,
    reason: ($reason | {runs, mongo, documents, queries: (.candidates.statusChannel.queries | with_entries(select(.key | contains("사유"))))}),
    planCache: $planCache,
    nextPage: $nextPage,
    nextPagePlan: $nextPagePlan
  }'

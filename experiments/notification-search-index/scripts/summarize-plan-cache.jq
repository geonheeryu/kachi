# 여러 번의 출력을 하나로 모음. 시간(ms)과 비는 작은 값부터 놓은 배열
def same_in_all: unique | if length == 1 then .[0] else error("회차마다 다른 값: \(.)") end;
def merged: {
  rows: map(.rows) | same_in_all,
  keys: map(.keys) | same_in_all,
  docs: map(.docs) | same_in_all,
  sorted: map(.sorted) | same_in_all,
  scans: map([.plan | scan("\\{[^}]*\\}")] | unique) | same_in_all,
  p50: map(.p50) | sort,
  p95: map(.p95) | sort
};
. as $runs
| {
    runs: length,
    mongo: map(.mongo) | same_in_all,
    documents: map(.documents) | same_in_all,
    hitFirst: map(.hitFirst) | merged,
    missFirst: { miss: map(.missFirst.miss) | merged, hit: map(.missFirst.hit) | merged },
    hinted: { miss: map(.hinted.miss) | merged, hit: map(.hinted.hit) | merged },
    hintedMissToMiss: map(.hinted.miss.p50 / .missFirst.miss.p50 * 100 | round / 100) | sort,
    hintedQueries: .[0].hintedQueries | with_entries(.key as $title | .value = ($runs | map(.hintedQueries[$title]) | merged))
  }

# 앞선 검색의 영향을 잰 여러 번의 출력을 하나로 모음. 비는 회차 순서의 배열
include "merged";
. as $runs
| {
    runs: length,
    mongo: map(.mongo) | same_in_all,
    documents: map(.documents) | same_in_all,
    hitFirst: map(.hitFirst) | merged,
    missFirst: { miss: map(.missFirst.miss) | merged, hit: map(.missFirst.hit) | merged },
    hinted: { miss: map(.hinted.miss) | merged, hit: map(.hinted.hit) | merged },
    hintedMissToMiss: map(.hinted.miss.p50 / .missFirst.miss.p50 * 100 | round / 100),
    hintedQueries: .[0].hintedQueries | with_entries(.key as $title | .value = ($runs | map(.hintedQueries[$title]) | merged))
  }

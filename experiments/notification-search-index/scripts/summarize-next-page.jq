# 다음 페이지를 잰 여러 번의 출력을 하나로 모음
include "merged";
. as $runs
| {
    runs: length,
    mongo: map(.mongo) | same_in_all,
    documents: map(.documents) | same_in_all,
    all: { miss: map(.all.miss) | merged, hit: map(.all.hit) | merged },
    recipient: { miss: map(.recipient.miss) | merged, any: map(.recipient.any) | merged },
    queries: .[0].queries | with_entries(.key as $title | .value = ($runs | map(.queries[$title]) | merged))
  }

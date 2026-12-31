# 후보 계획의 수를 잰 여러 번의 출력을 하나로 모음
include "merged";
def page: {
  plans: map(.plans) | same_in_all,
  miss: map(.miss) | merged,
  next: map(.next | map({ keys, docs, sorted })) | same_in_all,
  hit: map(.hit) | merged
};
{
  runs: length,
  mongo: map(.mongo) | same_in_all,
  documents: map(.documents) | same_in_all,
  first: map(.first) | page,
  or: map(.or) | page,
  nor: map(.nor) | page,
  norToOr: map(.nor.hit.p50 / .or.hit.p50 * 100 | round / 100)
}

# 여러 번의 출력을 하나로 모음. 시간(ms)과 비는 작은 값부터 놓은 배열
def same_in_all: unique | if length == 1 then .[0] else error("회차마다 다른 값: \(.)") end;
def ratio: . * 100 | round / 100;
. as $runs
| {
    runs: length,
    mongo: map(.mongo) | same_in_all,
    documents: map(.documents) | same_in_all,
    writesWithoutCandidate: { p50: map(.withoutCandidate.writes.p50) | sort, p95: map(.withoutCandidate.writes.p95) | sort },
    candidates: (
      .[0].candidates | with_entries(
        .key as $name
        | .value = {
            bytes: $runs | map(.candidates[$name].bytes) | same_in_all,
            writes: {
              p50: $runs | map(.candidates[$name].writes.p50) | sort,
              p95: $runs | map(.candidates[$name].writes.p95) | sort,
              toWithoutCandidate: $runs | map(.candidates[$name].writes.p50 / .withoutCandidate.writes.p50 | ratio) | sort
            },
            queries: (
              .value.queries | with_entries(
                .key as $title
                | .value = ($runs | map(.candidates[$name].queries[$title]) | {
                    rows: map(.rows) | same_in_all,
                    keys: map(.keys) | same_in_all,
                    docs: map(.docs) | same_in_all,
                    plan: map(.plan) | same_in_all,
                    p50: map(.p50) | sort,
                    p95: map(.p95) | sort
                  })
              )
            )
          }
      )
    )
  }

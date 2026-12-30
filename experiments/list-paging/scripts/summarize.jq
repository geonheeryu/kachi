# 여러 번의 출력을 하나로 모음. 시간(ms)과 비는 작은 값부터 놓은 배열
def same_in_all: unique | if length == 1 then .[0] else error("회차마다 다른 값: \(.)") end;
def ratio: . * 10 | round / 10;
. as $runs
| {
    runs: length,
    mongo: map(.mongo) | same_in_all,
    documents: map(.documents) | same_in_all,
    mine: map(.mine) | same_in_all,
    depths: [
      range($runs[0].depths | length) as $i
      | $runs | map(.depths[$i])
      | {
          depth: map(.depth) | same_in_all,
          same: map(.same) | same_in_all,
          offset: { keys: map(.offset.keys) | same_in_all, p50: map(.offset.p50) | sort, p95: map(.offset.p95) | sort },
          cursor: { keys: map(.cursor.keys) | same_in_all, p50: map(.cursor.p50) | sort, p95: map(.cursor.p95) | sort },
          offsetToCursor: map(.offset.p50 / .cursor.p50 | ratio) | sort
        }
    ],
    count: {
      p50: map(.count.p50) | sort,
      p95: map(.count.p95) | sort,
      toFirstCursorPage: map(.count.p50 / .depths[0].cursor.p50 | ratio) | sort
    },
    changes: map(.changes) | same_in_all
  }

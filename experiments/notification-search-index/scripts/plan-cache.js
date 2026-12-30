// 앞선 검색이 다음 검색의 계획에 주는 영향과 hint의 효과
load("/lab/common.js");

const SEARCH = "status_1_channel_1_requestedAt_-1__id_-1";
const RECEIVED = "recipientId_1_status_1_requestedAt_-1__id_-1";
const MISS = { contains: "status=404" };
const HIT = { contains: "SocketTimeout" };

function find(condition, hinted) {
  const cursor = list.find(filter(condition)).sort(sort).limit(SIZE);
  return hinted ? cursor.hint(condition.recipientId ? RECEIVED : SEARCH) : cursor;
}

// 마지막 실행이 실제로 읽은 양. explain은 계획 캐시를 쓰지 않아 profiler로 잼
function repeat(condition, hinted) {
  const values = [];
  let rows = 0;
  for (let i = 0; i < WARMUP + REPEAT; i++) values.push(elapsed(() => { rows = find(condition, hinted).toArray().length; }));
  lab.setProfilingLevel(2);
  find(condition, hinted).toArray();
  lab.setProfilingLevel(0);
  const last = lab.system.profile.find({ op: "query", ns: "search.notifications" }).sort({ ts: -1 }).limit(1).toArray()[0];
  return {
    rows,
    keys: last.keysExamined,
    docs: last.docsExamined,
    sorted: Boolean(last.hasSortStage),
    plan: last.planSummary,
    p50: percentile(values.slice(WARMUP), 0.5),
    p95: percentile(values.slice(WARMUP), 0.95)
  };
}

function forget() {
  list.getPlanCache().clear();
}

fill();
list.createIndex(CANDIDATES.statusChannel);
const result = { mongo: db.version(), documents: list.countDocuments() };
forget();
result.hitFirst = repeat(HIT, false);
forget();
result.missFirst = { miss: repeat(MISS, false), hit: repeat(HIT, false) };
forget();
result.hinted = { miss: repeat(MISS, true), hit: repeat(HIT, true) };
result.hintedQueries = Object.fromEntries(Object.entries(QUERIES).map(([title, condition]) => [title, repeat(condition, true)]));
print(JSON.stringify(result, null, 2));

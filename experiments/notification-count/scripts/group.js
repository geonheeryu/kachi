// 상태를 묶어 세는 방법 셋과 관리자의 최근 100건
load("/lab/common.js");

const CANDIDATES = {
  count: { keywords: 1, requestedAt: -1, status: 1 },
  countAndList: { keywords: 1, requestedAt: -1, _id: -1, status: 1 }
};

const countOf = (keyword, from) => [
  { $match: { keywords: keyword, requestedAt: { $gte: from, $lt: UNTIL } } },
  { $group: { _id: "$status", n: { $sum: 1 } } },
  { $project: { _id: { keyword: { $literal: keyword }, status: "$_id" }, n: 1 } }
];

const METHODS = {
  current: () => (keywords, from) => list.aggregate([
    { $match: { status: { $in: STATUSES }, channel: { $in: CHANNELS }, requestedAt: { $gte: from, $lt: UNTIL }, keywords: { $in: keywords } } },
    { $unwind: "$keywords" },
    { $match: { keywords: { $in: keywords } } },
    { $group: { _id: { keyword: "$keywords", status: "$status" }, n: { $sum: 1 } } }
  ], { hint: SEARCH }).toArray(),
  perKeyword: (index) => (keywords, from) => keywords.flatMap((it) => list.aggregate(countOf(it, from), { hint: index }).toArray()),
  union: (index) => (keywords, from) => list.aggregate([
    ...countOf(keywords[0], from),
    ...keywords.slice(1).map((it) => ({ $unionWith: { coll: "notifications", pipeline: countOf(it, from) } }))
  ], { hint: index }).toArray()
};

// 관리자의 알림 검색과 같은 조건, 순서, hint
function recent({ statuses = STATUSES, recipientId, contains }) {
  const where = { status: { $in: statuses }, channel: { $in: CHANNELS }, requestedAt: { $gte: new Date(START), $lt: UNTIL } };
  if (recipientId) where.recipientId = recipientId;
  if (contains) where.failureReason = { $regex: contains };
  return measure(() => ({
    rows: list.find(where).sort({ requestedAt: -1, _id: -1 }).limit(100).hint(recipientId ? RECEIVED : SEARCH).toArray().length
  }));
}

const RECENT = {
  "조건 없음": {},
  "실패(DEAD, OUTCOME_UNKNOWN)": { statuses: ["DEAD", "OUTCOME_UNKNOWN"] },
  "수신자 한 명": { recipientId: "user-7" },
  "맞는 것이 없는 사유": { statuses: STATUSES.filter((it) => it !== "SENT"), contains: "status=404" }
};

// 알림 하나의 접수부터 SENT까지 쓰는 저장 셋
function measureWrites() {
  const random = randomFrom(418);
  const values = [];
  for (let i = 0; i < 2_200; i++) {
    const it = { ...document(TOTAL + i, random), status: "REQUESTED" };
    values.push(elapsed(() => {
      list.insertOne(it);
      list.updateOne({ _id: it._id }, { $set: { status: "PROCESSING", claimedAt: it.requestedAt, lastTransitionAt: it.requestedAt } });
      list.updateOne({ _id: it._id }, { $set: { status: "SENT", claimedAt: null, lastTransitionAt: it.updatedAt } });
    }));
  }
  list.deleteMany({ requestedAt: { $gte: UNTIL } });
  return { p50: percentile(values.slice(200), 0.5), p95: percentile(values.slice(200), 0.95) };
}

fill();
const result = {
  mongo: db.version(),
  documents: list.countDocuments(),
  recent: Object.fromEntries(Object.entries(RECENT).map(([name, condition]) => [name, recent(condition)])),
  current: measureCounts(METHODS.current(), 10),
  writesBefore: measureWrites(),
  candidates: {}
};
for (const [name, key] of Object.entries(CANDIDATES)) {
  const index = list.createIndex(key);
  result.candidates[name] = {
    indexBytes: list.stats().indexSizes[index],
    perKeyword: measureCounts(METHODS.perKeyword(index)),
    union: measureCounts(METHODS.union(index)),
    writes: measureWrites()
  };
  list.dropIndex(index);
}
print(JSON.stringify(result, null, 2));

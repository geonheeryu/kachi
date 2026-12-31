// 관리자의 알림 검색에 쓸 index 세 안의 비교
load("/lab/common.js");

// 알림 하나의 접수부터 SENT까지 쓰는 저장 셋
function measureWrites(offset) {
  const values = [];
  for (let i = 0; i < 2_200; i++) {
    const it = { ...document(TOTAL + offset + i), status: "REQUESTED" };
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
const result = { mongo: db.version(), documents: list.countDocuments(), withoutCandidate: { writes: measureWrites(0) }, candidates: {} };
for (const [name, key] of Object.entries(CANDIDATES)) {
  const indexName = list.createIndex(key);
  result.candidates[name] = {
    bytes: list.stats().indexSizes[indexName],
    queries: Object.fromEntries(Object.entries(QUERIES).map(([title, condition]) => [title, measure(condition)])),
    writes: measureWrites(0)
  };
  list.dropIndex(indexName);
}
print(JSON.stringify(result, null, 2));

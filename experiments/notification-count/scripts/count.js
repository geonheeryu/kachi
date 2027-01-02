// 키워드와 상태마다 따로 세는 방법 둘
load("/lab/common.js");

const where = (keyword, status, from) => ({ keywords: keyword, status, requestedAt: { $gte: from, $lt: UNTIL } });
const eachStatus = (count) => (keywords, from) => keywords.flatMap((keyword) =>
  STATUSES.map((status) => ({ keyword, status, n: count(where(keyword, status, from)) })).filter((it) => it.n > 0));

fill();
const index = list.createIndex({ keywords: 1, status: 1, requestedAt: -1 });
const result = {
  mongo: db.version(),
  documents: list.countDocuments(),
  indexBytes: list.stats().indexSizes[index],
  countCommand: measureCounts(eachStatus((query) => lab.runCommand({ count: "notifications", query, hint: index }).n)),
  countDocuments: measureCounts(eachStatus((query) => list.countDocuments(query, { hint: index })))
};
print(JSON.stringify(result, null, 2));

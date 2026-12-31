// 다음 페이지의 조회가 앞선 검색의 영향을 받는지와 읽는 양
load("/lab/common.js");

fill();
list.createIndex(CANDIDATES.statusChannel);
// 기간의 가운데에 있는 알림 바로 뒤에서 이어 읽음
const after = document(TOTAL / 2);
const next = (condition) => ({ ...condition, after });
const result = { mongo: db.version(), documents: list.countDocuments() };
forget();
result.all = { miss: repeat(next(MISS), true), hit: repeat(next(HIT), true) };
forget();
const recipient = QUERIES["수신자"];
result.recipient = { miss: repeat(next({ ...recipient, ...MISS }), true), any: repeat(next(recipient), true) };
result.queries = Object.fromEntries(Object.entries(QUERIES).map(([title, condition]) => [title, repeat(next(condition), true)]));
print(JSON.stringify(result, null, 2));

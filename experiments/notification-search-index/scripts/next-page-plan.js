// 맞는 것이 없는 검색 바로 뒤의 실행이 읽는 양과 다음 페이지의 조건마다 후보 계획의 수
load("/lab/common.js");

fill();
list.createIndex(CANDIDATES.statusChannel);
const after = document(TOTAL / 2);
const PAGES = { first: {}, or: { after }, nor: { after, exclude: true } };

function measurePage(page) {
  forget();
  const miss = repeat({ ...MISS, ...page }, true);
  const next = [1, 2, 3, 4, 5].map(() => executed({ ...HIT, ...page }, true));
  const plans = find({ ...HIT, ...page }, true).explain().queryPlanner.rejectedPlans.length + 1;
  return { plans, miss, next, hit: repeat({ ...HIT, ...page }, true) };
}

const result = { mongo: db.version(), documents: list.countDocuments() };
for (const [title, page] of Object.entries(PAGES)) result[title] = measurePage(page);
print(JSON.stringify(result, null, 2));

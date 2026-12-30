// 앞선 검색이 다음 검색의 계획에 주는 영향과 hint의 효과
load("/lab/common.js");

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

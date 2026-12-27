// compare.mjs의 입력. 저장된 기사의 벡터, 시각, 판정기의 결과를 한 줄에 하나씩 낸다. 제목과 주소는 내지 않는다
const g=db.getSiblingDB('kachi_story');
g.story_articles.find({}).sort({attachedAt:1}).forEach(d=>print(JSON.stringify({v:(d.embedding.buffer?Buffer.from(d.embedding.buffer):d.embedding).toString('base64'),pub:+d.publishedAt,col:+d.collectedAt,at:+d.attachedAt,j:d.decision.type==='JUDGED'?d.decision.merged:null,press:d.source==='NAVER'&&/mnews\/article\/(077|091)\//.test(d.url)})));
const act=g.stories.find({mergedInto:null},{articleCount:1}).toArray().map(s=>s.articleCount).sort((a,b)=>b-a);
print(JSON.stringify({saved:act}));

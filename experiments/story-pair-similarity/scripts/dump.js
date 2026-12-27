// compare.mjs의 입력. 기사마다 한 줄, 마지막 줄에 story와 병합 기록. 제목, 주소, id는 내지 않음
const database = db.getSiblingDB('kachi_story');
const bytesOf = embedding => embedding.buffer ? Buffer.from(embedding.buffer) : embedding;

const stories = database.stories.find({}, { centroid: 0, keywords: 0 }).sort({ openedAt: 1, _id: 1 }).toArray();
const numberOf = new Map(stories.map((s, i) => [s._id.toString(), i]));
const openedWith = new Map();
stories.forEach((s, i) => openedWith.set(+s.openedAt, [...(openedWith.get(+s.openedAt) ?? []), i]));

database.story_articles.find({}).sort({ attachedAt: 1, _id: 1 }).forEach(d => {
  const opened = openedWith.get(+d.attachedAt) ?? [];
  print(JSON.stringify({
    v: bytesOf(d.embedding).toString('base64'),
    pub: +d.publishedAt, col: +d.collectedAt, at: +d.attachedAt,
    j: d.decision.type === 'JUDGED' ? d.decision.merged : null,
    press: d.source === 'NAVER' && /mnews\/article\/(077|091)\//.test(d.url),
    first: d.decision.merged ? numberOf.get(d.decision.candidateStoryId.toString()) : (opened.length === 1 ? opened[0] : null),
  }));
});

const uuids = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/g;
const plain = id => id.toString().match(uuids)[0];
const numberOfPlain = new Map(stories.map((s, i) => [plain(s._id), i]));
print(JSON.stringify({
  stories: stories.map(s => ({ count: s.articleCount, absorbed: s.mergedInto != null })),
  merges: database.story_outboxes.find({ eventType: 'MERGED' }).sort({ _id: 1 }).toArray().map(e => {
    const [source, survivor] = e.eventKey.match(uuids).map(id => numberOfPlain.get(id));
    return { source, survivor, at: +e.createdAt };
  }),
}));

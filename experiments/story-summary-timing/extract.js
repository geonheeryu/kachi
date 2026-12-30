// story-service가 발행한 이벤트를 events.csv의 꼴로 출력한다(story, 제목은 번호로 바꾸고 주소는 싣지 않음)
const number = (map, key) => map.get(key) ?? map.set(key, map.size + 1).get(key);
const normalized = (title) => title.replace(/ - [^-]+$/, '').replace(/[^\p{L}\p{N}]/gu, '').toLowerCase();

const events = db.story_outboxes.find({ eventType: { $in: ['ARTICLE_ATTACHED', 'MERGED'] } }).toArray()
  .map(({ eventType, payload }) => ({ eventType, ...JSON.parse(payload) }))
  .map((event) => ({ ...event, at: Date.parse(event.attachedAt ?? event.mergedAt) }))
  .sort((a, b) => a.at - b.at);

const stories = new Map();
const titles = new Map();
const keywords = new Map();
print('second,event,story,detail,newKeyword');
for (const event of events) {
  const second = Math.round((event.at - events[0].at) / 1000);
  const story = number(stories, event.storyId);
  const detail = event.eventType === 'MERGED' ? number(stories, event.mergedStoryId) : number(titles, normalized(event.title));
  const known = keywords.get(event.storyId) ?? new Set();
  const newKeyword = event.storyKeywords.some((keyword) => !known.has(keyword)) ? 1 : 0;
  keywords.set(event.storyId, new Set([...known, ...event.storyKeywords]));
  print([second, event.eventType === 'MERGED' ? 'merged' : 'attached', story, detail, newKeyword].join(','));
}

// story-service가 발행한 이벤트의 시각으로 요약 시점을 다시 계산해 요약 규칙을 비교한다
// 실행: node simulate.mjs events.csv
import { readFileSync } from 'node:fs';

const MINUTE = 60;
const MIN_NEW_ARTICLES = 3;
const MAX_WAIT = 60 * MINUTE;
const MAX_ARTICLES_PER_VERSION = 50;
const TICK_DELAY = 5 * MINUTE;
const STORIES_PER_TICK = 20;
const LLM_SECONDS = 13;
const WARM_UP = 120 * MINUTE;

const events = readFileSync(process.argv[2], 'utf8').trim().split('\n').slice(1)
  .map((line) => line.split(','))
  .map(([at, event, story, detail, newKeyword]) => ({ at: Number(at), event, story, detail, newKeyword: newKeyword === '1' }));

function run({ firstWait, minInterval, skipSameTitle }) {
  const stories = new Map();
  const summaries = [];
  const waits = [];
  const repeated = [];
  const merges = [];
  let next = 0;

  const summarize = (story, finishedAt) => {
    const taken = story.pending.splice(0, MAX_ARTICLES_PER_VERSION);
    summaries.push({ at: finishedAt, first: story.last === null, openedAt: story.openedAt, articles: taken.length });
    for (const { at } of taken) waits.push({ at, wait: finishedAt - at });
    story.last = finishedAt;
  };
  const full = (story, now) =>
    story.pending.length >= MIN_NEW_ARTICLES && (story.last === null || now >= story.last + minInterval);
  const due = (story, now) => story.pending.length > 0 &&
    (full(story, now) || now >= (story.last === null ? story.pending[0].at + firstWait : story.last + MAX_WAIT));
  const resolve = (id) => {
    const story = stories.get(id);
    return story?.mergedInto ? resolve(story.mergedInto) : story;
  };
  const attach = ({ story: id, at, detail: title, newKeyword }) => {
    if (!stories.has(id)) stories.set(id, { openedAt: at, last: null, pending: [], titles: new Map(), mergedInto: null });
    const story = resolve(id);
    const same = story.titles.has(title) && !newKeyword;
    if (same) repeated.push({ at, title, after: at - story.titles.get(title) });
    story.titles.set(title, at);
    if (same && skipSameTitle) return;
    story.pending.push({ at, title });
    if (full(story, at)) summarize(story, at);
  };
  const merge = ({ story: id, at, detail: absorbedId }) => {
    const absorbed = stories.get(absorbedId);
    const story = resolve(id);
    merges.push({ at, bothSummarized: absorbed.last !== null && story.last !== null });
    story.pending = [...story.pending, ...absorbed.pending].sort((a, b) => a.at - b.at);
    for (const { at: attachedAt, title } of absorbed.pending) story.titles.set(title, Math.max(attachedAt, story.titles.get(title) ?? 0));
    absorbed.pending = [];
    absorbed.mergedInto = id;
    if (full(story, at)) summarize(story, at);
  };
  const receiveUntil = (now) => {
    for (; next < events.length && events[next].at <= now; next++) {
      (events[next].event === 'merged' ? merge : attach)(events[next]);
    }
  };

  const end = events.at(-1).at + 3 * MAX_WAIT;
  for (let now = MINUTE; now < end; now += TICK_DELAY) {
    receiveUntil(now);
    const targets = [...stories.values()].filter((story) => due(story, now))
      .sort((a, b) => a.pending[0].at - b.pending[0].at).slice(0, STORIES_PER_TICK);
    for (const story of targets) {
      receiveUntil(now);
      if (!due(story, now)) continue;
      summarize(story, now + LLM_SECONDS);
      now += LLM_SECONDS;
    }
  }
  return { stories: [...stories.values()], summaries, waits, repeated, merges };
}

const percentile = (values, p) => [...values].sort((a, b) => a - b)[Math.floor(values.length * p)];
const quantiles = (seconds) => `${Math.round(percentile(seconds, 0.5) / MINUTE)}/${Math.round(percentile(seconds, 0.9) / MINUTE)}`;
const wait = (minutes) => ({ firstWait: minutes * MINUTE, minInterval: 30 * MINUTE, skipSameTitle: true });
const rules = [
  ['지금', { firstWait: MAX_WAIT, minInterval: 0, skipSameTitle: false }],
  ['간격 30분', { firstWait: MAX_WAIT, minInterval: 30 * MINUTE, skipSameTitle: false }],
  ['간격 30분, 같은 제목 제외', wait(60)],
  ...[30, 20, 10, 5, 0].map((minutes) => [`간격 30분, 같은 제목 제외, 첫 대기 ${minutes}분`, wait(minutes)]),
];

for (const [label, from, to] of [['전체', 0, Infinity], ['처음 2시간', 0, WARM_UP], ['그 뒤', WARM_UP, Infinity], ['4시간 뒤', 2 * WARM_UP, Infinity]]) {
  const inRange = ({ at }) => at >= from && at < to;
  console.log(`\n### ${label}\n`);
  console.log('| 규칙 | 요약 | 합쳐지기 전에 둘 다 요약한 story | 기사 2건 이상으로 만든 첫 요약 | 첫 요약까지 p50/p90(분) | 기사마다 p50/p90(분) |');
  console.log('| --- | --- | --- | --- | --- | --- |');
  for (const [name, rule] of rules) {
    const r = run(rule);
    const firsts = r.summaries.filter((s) => s.first && inRange({ at: s.openedAt }));
    console.log(`| ${name} | ${r.summaries.filter(inRange).length} | ${r.merges.filter(inRange).filter((m) => m.bothSummarized).length} | ${firsts.filter((s) => s.articles > 1).length} | ${quantiles(firsts.map((s) => s.at - s.openedAt))} | ${quantiles(r.waits.filter(inRange).map((w) => w.wait))} |`);
  }
  const base = run(rules[0][1]);
  const opened = base.stories.filter((s) => inRange({ at: s.openedAt })).length;
  console.log(`\n- 기사 ${events.filter((e) => e.event === 'attached' && inRange(e)).length}건, 새로 열린 story ${opened}개, 합쳐진 story ${base.merges.filter(inRange).length}개`);
  console.log(`- 새 키워드 없이 같은 story에 제목이 같은 기사가 먼저 있던 기사 ${base.repeated.filter(inRange).length}건(앞 기사와 6시간 넘게 떨어진 것 ${base.repeated.filter(inRange).filter(({ after }) => after > 360 * MINUTE).length}건)`);
}

// 저장된 기사의 도착 시각으로 요약 시점을 다시 계산해 요약 규칙을 비교한다
// 실행: node simulate.mjs arrivals.csv
import { readFileSync } from 'node:fs';

const MINUTE = 60;
const MIN_NEW_ARTICLES = 3;
const MAX_WAIT = 60 * MINUTE;
const MAX_ARTICLES_PER_VERSION = 50;
const TICK_DELAY = 5 * MINUTE;
const STORIES_PER_TICK = 20;
const LLM_SECONDS = 13;
const WARM_UP = 120 * MINUTE;

const arrivals = readFileSync(process.argv[2], 'utf8').trim().split('\n').slice(1)
  .map((line) => line.split(',').map(Number))
  .map(([story, at, title]) => ({ story, at, title }))
  .sort((a, b) => a.at - b.at);

function run({ firstWait, minInterval, skipSameTitle }) {
  const stories = new Map();
  const summaries = [];
  const waits = [];
  const skipped = [];
  let next = 0;

  const summarize = (story, finishedAt) => {
    const taken = story.pending.splice(0, MAX_ARTICLES_PER_VERSION);
    summaries.push({ at: finishedAt, first: story.last === null, openedAt: story.openedAt, articles: taken.length });
    for (const at of taken) waits.push({ at, wait: finishedAt - at });
    story.last = finishedAt;
  };
  const full = (story, now) =>
    story.pending.length >= MIN_NEW_ARTICLES && (story.last === null || now >= story.last + minInterval);
  const due = (story, now) => story.pending.length > 0 &&
    (full(story, now) || now >= (story.last === null ? story.pending[0] + firstWait : story.last + MAX_WAIT));
  const receiveUntil = (now) => {
    for (; next < arrivals.length && arrivals[next].at <= now; next++) {
      const { story: id, at, title } = arrivals[next];
      if (!stories.has(id)) stories.set(id, { openedAt: at, last: null, pending: [], titles: new Set() });
      const story = stories.get(id);
      const repeated = story.titles.has(title);
      story.titles.add(title);
      if (repeated) skipped.push(at);
      if (repeated && skipSameTitle) continue;
      story.pending.push(at);
      if (full(story, at)) summarize(story, at);
    }
  };

  const end = arrivals.at(-1).at + 3 * MAX_WAIT;
  for (let now = MINUTE; now < end; now += TICK_DELAY) {
    receiveUntil(now);
    const targets = [...stories.values()].filter((story) => due(story, now))
      .sort((a, b) => a.pending[0] - b.pending[0]).slice(0, STORIES_PER_TICK);
    for (const story of targets) {
      receiveUntil(now);
      if (story.pending.length === 0) continue;
      summarize(story, now + LLM_SECONDS);
      now += LLM_SECONDS;
    }
  }
  return { stories: [...stories.values()], summaries, waits, skipped };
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

for (const [label, from, to] of [['처음 2시간', 0, WARM_UP], ['그 뒤', WARM_UP, Infinity]]) {
  const inRange = (at) => at >= from && at < to;
  console.log(`\n${label}\n`);
  console.log('| 규칙 | 요약 | 기사 2건 이상으로 만든 첫 요약 | 첫 요약까지 p50/p90(분) | 기사마다 p50/p90(분) |');
  console.log('| --- | --- | --- | --- | --- |');
  for (const [name, rule] of rules) {
    const r = run(rule);
    const made = r.summaries.filter(({ at }) => inRange(at));
    const firsts = r.summaries.filter((s) => s.first && inRange(s.openedAt));
    const first = firsts.map((s) => s.at - s.openedAt);
    const each = r.waits.filter(({ at }) => inRange(at)).map((w) => w.wait);
    console.log(`| ${name} | ${made.length} | ${firsts.filter((s) => s.articles > 1).length} | ${quantiles(first)} | ${quantiles(each)} |`);
  }
  const received = arrivals.filter(({ at }) => inRange(at));
  const opened = new Map();
  for (const { story, at } of arrivals) opened.set(story, [...(opened.get(story) ?? []), at]);
  const own = [...opened.values()].filter(([at]) => inRange(at));
  const joined = (minutes) => own.filter(([a, b]) => b - a <= minutes * MINUTE).length;
  console.log(`\n기사 ${received.length}건, 새로 열린 story ${own.length}개`);
  console.log(`첫 기사 뒤 60분 안에 둘째 기사가 붙은 story ${joined(60)}개, 30분 안 ${joined(30)}개, 10분 안 ${joined(10)}개`);
  if (from > 0) {
    const counts = [4, 8].map((hours) => [rules[0], rules[5]]
      .map(([, rule]) => run(rule).summaries.filter(({ at }) => at >= hours * 60 * MINUTE).length));
    console.log(`첫 대기 10분 규칙의 요약은 4시간 뒤부터 ${counts[0].join('회에서 ')}회, 8시간 뒤부터 ${counts[1].join('회에서 ')}회`);
  }
  console.log(`같은 story에 제목이 같은 기사가 먼저 있던 기사 ${run(rules[0][1]).skipped.filter(inRange).length}건`);
}

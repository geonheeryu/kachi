// 저장된 기사로 story 조립을 다시 돌리는 재현과 지표. compare.mjs, predict.mjs, sample.mjs가 씀
import { readFileSync } from 'node:fs';

export const HOUR = 3_600_000, MINUTE = 60_000;
export const HIGH = 0.7, LOW = 0.6;
const POLICY = {
  candidates: 10, recent: 5, maxArticles: 500, candidateWindow: 72 * HOUR,
  closeAfter: 48 * HOUR, closeLimit: 100, closeBeforeMerge: MINUTE,
  scanWindow: 24 * HOUR, scanLimit: 200,
};
const SUMMARY = { articles: 3, wait: HOUR };
export const RULES = {
  'ADR 033의 규칙': { merge: 'centroid', attach: 'centroid' },
  '병합만 기사 쌍 평균': { merge: 'pair', attach: 'centroid' },
  '부착만 비교 기사의 최대': { merge: 'centroid', attach: 'article' },
  '고른 안': { merge: 'pair', attach: 'article' },
  '모두 기사 쌍 평균': { merge: 'pair', attach: 'pair' },
};
export const OLD = RULES['ADR 033의 규칙'], NEW = RULES['고른 안'];

const [file, firstMerges = '', interval, stopped] = process.argv.slice(2);
export const REST = process.argv.slice(6);
const STARTS = firstMerges.split(',').map(Date.parse), MERGE_EVERY = Number(interval), STOPPED = Date.parse(stopped);
if ([...STARTS, STOPPED].some(Number.isNaN) || !(MERGE_EVERY >= 0)) throw new Error('첫 병합 틱, 틱 간격, 앱을 멈춘 시각이 필요합니다');
// 간격이 0이면 적은 시각이 모든 틱
const ticksOf = delay => MERGE_EVERY === 0 ? STARTS.map(at => at + delay) : STARTS.flatMap((start, n) => {
  const ticks = [];
  for (let at = start + delay; at < (STARTS[n + 1] ?? STOPPED + 1 - delay) + delay; at += MERGE_EVERY) ticks.push(at);
  return ticks;
});
const rows = readFileSync(file, 'utf8').trim().split('\n').map(line => JSON.parse(line));
const saved = rows.pop();

const vectorOf = text => {
  const bytes = Buffer.from(text, 'base64');
  const start = bytes.length % 4096 === 0 ? 0 : 2;
  return Float32Array.from({ length: (bytes.length - start) >> 2 }, (_, i) => bytes.readFloatLE(start + i * 4));
};
export const articles = rows.map((row, i) => ({
  i, at: row.at, collectedAt: row.col, publishedAt: row.pub, press: row.press, judged: row.j, first: row.first, vector: vectorOf(row.v),
}));
export const cosine = articles.map(() => new Float32Array(articles.length));
for (const a of articles) for (let j = 0; j <= a.i; j++) {
  let dot = 0;
  for (let k = 0; k < a.vector.length; k++) dot += a.vector[k] * articles[j].vector[k];
  cosine[a.i][j] = cosine[j][a.i] = dot;
}

const neighbors = articles.map(a => Uint32Array.from(articles.keys()).sort((x, y) => cosine[a.i][y] - cosine[a.i][x] || x - y));

// sum[i]는 기사 i와 story의 기사 전체의 코사인 합, self는 story 안 모든 순서쌍의 코사인 합
const newStory = openedAt => ({ articles: [], sum: new Float64Array(articles.length), self: 0, openedAt, lastPublishedAt: 0, open: true });
const add = (story, a) => {
  story.self += 2 * story.sum[a.i] + cosine[a.i][a.i];
  for (let i = 0; i < story.sum.length; i++) story.sum[i] += cosine[a.i][i];
  story.articles.push(a);
  story.lastPublishedAt = Math.max(story.lastPublishedAt, a.publishedAt);
};
const crossSum = (a, b) => b.articles.reduce((sum, x) => sum + a.sum[x.i], 0);
const meanPair = (a, b) => crossSum(a, b) / (a.articles.length * b.articles.length);
const centroidCosine = (a, b) => crossSum(a, b) / Math.sqrt(a.self * b.self);
const absorb = (survivor, source) => {
  survivor.self += source.self + 2 * crossSum(survivor, source);
  for (let i = 0; i < survivor.sum.length; i++) survivor.sum[i] += source.sum[i];
  survivor.articles = survivor.articles.concat(source.articles).sort((x, y) => x.at - y.at || x.i - y.i);
  survivor.lastPublishedAt = Math.max(survivor.lastPublishedAt, source.lastPublishedAt);
  source.open = false; source.absorbed = true;
};

// judged는 기사마다 판정기의 결과, chosen은 판정기가 붙인 기사마다 고른 story에 그때 들어 있던 기사
export function assemble(input, rule, attachUnjudged, { delay = 0, judged = JUDGED, chosen = actual.chosen } = {}) {
  const stories = [], indexed = [], storyOf = new Map(), zone = new Map();
  const mergeAt = rule.mergeAt ?? HIGH;
  const closenesses = [];

  // 색인 검색. 닫힌 story의 기사는 색인에서 지워져 없음
  const nearest = (score, since) => {
    const top = [];
    for (const x of indexed) {
      if (x.collectedAt < since || !storyOf.get(x.i).open) continue;
      const value = score[x.i];
      if (top.length === POLICY.candidates && value <= top.at(-1)[1]) continue;
      let at = top.length;
      while (at > 0 && top[at - 1][1] < value) at--;
      top.splice(at, 0, [x, value]);
      if (top.length > POLICY.candidates) top.pop();
    }
    return top.map(([x]) => x);
  };

  const nearestTo = (a, since) => {
    const top = [];
    for (const i of neighbors[a.i]) {
      if (!storyOf.has(i) || articles[i].collectedAt < since || !storyOf.get(i).open) continue;
      if (top.push(articles[i]) === POLICY.candidates) break;
    }
    return top;
  };

  const closeIdle = now => stories.filter(s => s.open && now - s.lastPublishedAt > POLICY.closeAfter)
    .sort((x, y) => x.lastPublishedAt - y.lastPublishedAt).slice(0, POLICY.closeLimit).forEach(s => { s.open = false; });

  const mergeOpen = now => {
    const closeness = rule.merge === 'centroid' ? centroidCosine : meanPair;
    const scanned = stories.filter(s => s.open && s.openedAt >= now - POLICY.scanWindow)
      .sort((x, y) => y.openedAt - x.openedAt).slice(0, POLICY.scanLimit);
    for (const s of scanned) {
      if (!s.open) continue;
      const partners = [...new Set(nearest(s.sum, now - POLICY.candidateWindow).map(x => storyOf.get(x.i)))].filter(o => o !== s)
        .map(o => [o, closeness(s, o)]).sort((x, y) => y[1] - x[1]);
      for (const [o, before] of partners) {
        if (!s.open) break;
        // centroid 규칙은 후보를 고를 때, 기사 쌍 평균 규칙은 합치기 직전에 기준값과 비교함
        const value = rule.merge === 'centroid' ? before : closeness(s, o);
        if (value < mergeAt || !o.open || s.articles.length + o.articles.length > POLICY.maxArticles) continue;
        const [survivor, source] = s.openedAt <= o.openedAt ? [s, o] : [o, s];
        for (const x of source.articles) storyOf.set(x.i, survivor);
        absorb(survivor, source);
        closenesses.push(value);
      }
    }
  };
  const jobs = ticksOf(delay).flatMap(at => [{ at: at - POLICY.closeBeforeMerge, run: closeIdle }, { at, run: mergeOpen }]);
  const runJobsUntil = now => {
    while (jobs.length && jobs[0].at <= now) { const { at, run } = jobs.shift(); run(at); }
  };

  const attachScore = (a, s, found) => {
    if (rule.attach === 'pair') return s.sum[a.i] / s.articles.length;
    const byArticle = Math.max(...s.articles.slice(-POLICY.recent).concat(found).map(x => cosine[a.i][x.i]));
    return rule.attach === 'centroid' ? Math.max(byArticle, s.sum[a.i] / Math.sqrt(s.self)) : byArticle;
  };

  for (const a of input) {
    runJobsUntil(a.at);
    const hits = new Map();
    for (const x of nearestTo(a, a.at - POLICY.candidateWindow)) {
      const s = storyOf.get(x.i);
      if (s.articles.length < POLICY.maxArticles) hits.set(s, [...(hits.get(s) ?? []), x]);
    }
    const scored = [...hits].map(([s, found]) => [s, attachScore(a, s, found)]).sort((x, y) => y[1] - x[1]);
    let [best, score] = scored[0] ?? [null, -1];
    if (score < HIGH) {
      const attach = score >= LOW && (judged[a.i] ?? attachUnjudged);
      if (attach && chosen[a.i]) {
        const overlap = s => s.articles.reduce((n, x) => n + chosen[a.i].has(x.i), 0);
        best = scored.filter(([, value]) => value >= LOW).map(([s]) => [s, overlap(s)]).sort((x, y) => y[1] - x[1])[0][0];
      }
      if (score >= LOW) zone.set(a.i, { attach, chosen: attach ? new Set(best.articles.map(x => x.i)) : null });
      if (!attach) { best = newStory(a.at); stories.push(best); }
    }
    add(best, a); storyOf.set(a.i, best); indexed.push(a);
  }
  if (input.at(-1) === articles.at(-1)) runJobsUntil(STOPPED);
  return { stories: stories.filter(s => !s.absorbed), storyOf, merges: closenesses.length, closenesses, zone };
}

// 저장된 story. 기사가 처음 붙은 story와 병합 기록을 시각 순서로 다시 적용함
function restore() {
  const unknown = articles.filter(a => a.first == null).length;
  if (unknown) throw new Error(`처음 붙은 story를 모르는 기사 ${unknown}건`);
  const stories = saved.stories.map(() => newStory(0)), pending = [...articles], means = [], chosen = [];
  const attachUntil = at => { while (pending.length && pending[0].at <= at) { const a = pending.shift(); if (a.judged) chosen[a.i] = new Set(stories[a.first].articles.map(x => x.i)); add(stories[a.first], a); } };
  for (const { source, survivor, at } of saved.merges) {
    attachUntil(at);
    means.push(meanPair(stories[survivor], stories[source]));
    absorb(stories[survivor], stories[source]);
  }
  attachUntil(Infinity);
  const wrong = stories.filter((s, n) => !!s.absorbed !== saved.stories[n].absorbed || (!s.absorbed && s.articles.length !== saved.stories[n].count)).length;
  const kept = stories.filter(s => !s.absorbed);
  const storyOf = new Map(kept.flatMap(s => s.articles.map(a => [a.i, s])));
  return { stories: kept, storyOf, merges: saved.merges.length, means, wrong, chosen };
}

export function measure(input, { stories, storyOf, merges }) {
  let far = 0, inStory = 0;
  for (const { articles: list } of stories) for (let x = 0; x < list.length; x++) for (let y = x + 1; y < list.length; y++) {
    inStory++; if (cosine[list[x].i][list[y].i] < LOW) far++;
  }
  let near = 0, together = 0, ratioSum = 0, withNear = 0;
  for (const a of input) {
    let mine = 0, same = 0;
    for (const b of input) if (a !== b && cosine[a.i][b.i] >= HIGH) { mine++; if (storyOf.get(a.i) === storyOf.get(b.i)) same++; }
    near += mine; together += same;
    if (mine) { withNear++; ratioSum += same / mine; }
  }
  let summaries = 0, single = 0;
  for (const { articles: list } of stories) {
    let waiting = 0, since = 0;
    const emit = () => { summaries++; if (waiting === 1) single++; waiting = 0; };
    for (const a of list) {
      if (waiting && a.at - since >= SUMMARY.wait) emit();
      if (!waiting) since = a.at;
      if (++waiting === SUMMARY.articles) emit();
    }
    if (waiting) emit();
  }
  return { story: stories.length, merges, largest: Math.max(...stories.map(s => s.articles.length)),
    far: 100 * far / inStory, nearByPair: 100 * together / near, nearByArticle: 100 * ratioSum / withNear, summaries, single };
}

// story마다 기사 한 건을 떼는 분리 요청을 거절하는 수
export function splitOne({ stories }) {
  const count = { all: 0, byCentroid: 0, byPair: 0, far: 0, farByCentroid: 0 };
  for (const s of stories) if (s.articles.length > 1) for (const a of s.articles) {
    const cross = s.sum[a.i] - cosine[a.i][a.i], rest = s.self - 2 * cross - cosine[a.i][a.i];
    const pair = cross / (s.articles.length - 1), centroid = cross / Math.sqrt(rest);
    count.all++;
    if (centroid >= HIGH) count.byCentroid++;
    if (pair >= HIGH) count.byPair++;
    if (pair < LOW) { count.far++; if (centroid >= HIGH) count.farByCentroid++; }
  }
  return count;
}

const JUDGED = articles.map(a => a.judged);
export const actual = restore();
export const f = n => n.toFixed(1), signed = n => (n > 0 ? '+' : '') + n.toFixed(1);
export const UNJUDGED = [[false, '붙이지 않음'], [true, '붙임']];

const filtered = articles.filter(a => a.collectedAt - a.publishedAt <= 48 * HOUR && !a.press);
const half = articles.length >> 1;
export const samples = {
  '전체': articles, '필터한 기사': filtered,
  '먼저 들어온 절반': articles.slice(0, half), '나중에 들어온 절반': articles.slice(half),
  '첫 1시간 뒤의 기사': articles.filter(a => a.at >= articles[0].at + HOUR),
};

// 저장된 기사로 story 조립을 다시 돌려 ADR 033의 규칙과 ADR 073의 규칙을 비교한다.
// 실행: node compare.mjs <기사 JSON lines> [첫 병합 job의 시각]
import { readFileSync } from 'node:fs';

const HOUR = 3_600_000;
const POLICY = {
  high: 0.7, low: 0.6, candidates: 10, recent: 5, maxArticles: 500,
  candidateWindow: 72 * HOUR, closeAfter: 48 * HOUR, scanWindow: 24 * HOUR, mergeEvery: HOUR / 6,
};
const SUMMARY = { articles: 3, wait: HOUR };

const rows = readFileSync(process.argv[2], 'utf8').trim().split('\n').map(line => JSON.parse(line));
if (rows.at(-1).saved) rows.pop();
const firstJob = Date.parse(process.argv[3] ?? '2026-12-25T21:39:16Z');

const vectorOf = text => {
  const bytes = Buffer.from(text, 'base64');
  const start = bytes.length % 4096 === 0 ? 0 : 2;
  return Float32Array.from({ length: (bytes.length - start) >> 2 }, (_, i) => bytes.readFloatLE(start + i * 4));
};
const articles = rows.map((row, i) => ({ i, at: row.at, collectedAt: row.col, publishedAt: row.pub, press: row.press, judged: row.j, vector: vectorOf(row.v) }));
const cosine = articles.map(() => new Float32Array(articles.length));
for (const a of articles) for (let j = 0; j <= a.i; j++) {
  let dot = 0;
  for (let k = 0; k < a.vector.length; k++) dot += a.vector[k] * articles[j].vector[k];
  cosine[a.i][j] = cosine[j][a.i] = dot;
}

// 기사 쌍 코사인의 합
const pairSum = (left, right) => { let sum = 0; for (const x of left) for (const y of right) sum += cosine[x.i][y.i]; return sum; };

function assemble(input, rule, attachUnjudged) {
  const stories = [], indexed = [], storyOf = new Map();
  let job = firstJob - POLICY.mergeEvery;
  let merges = 0;

  const closeness = (a, b) => rule === 'centroid'
    ? pairSum(a.articles, b.articles) / Math.sqrt(a.self * b.self)
    : pairSum(a.articles, b.articles) / (a.articles.length * b.articles.length);
  const nearest = (score, since) => indexed.filter(x => x.collectedAt >= since).map(x => [x, score(x)])
    .sort((x, y) => y[1] - x[1]).slice(0, POLICY.candidates).map(([x]) => x);

  const runJob = now => {
    for (const s of stories) if (s.open && now - s.lastPublishedAt >= POLICY.closeAfter) s.open = false;
    for (const s of stories.filter(s => s.open && s.openedAt >= now - POLICY.scanWindow)) {
      if (!s.open) continue;
      const near = nearest(x => { let sum = 0; for (const y of s.articles) sum += cosine[x.i][y.i]; return sum; }, now - POLICY.candidateWindow);
      const partners = [...new Set(near.map(x => storyOf.get(x.i)))].filter(o => o !== s && o.open)
        .map(o => [o, closeness(s, o)]).filter(([, value]) => value >= POLICY.high).sort((x, y) => y[1] - x[1]);
      for (const [o] of partners) {
        if (!s.open || !o.open || s.articles.length + o.articles.length > POLICY.maxArticles) continue;
        if (rule === 'pair' && closeness(s, o) < POLICY.high) continue;
        const [survivor, source] = s.openedAt <= o.openedAt ? [s, o] : [o, s];
        survivor.self += source.self + 2 * pairSum(survivor.articles, source.articles);
        survivor.articles = survivor.articles.concat(source.articles).sort((x, y) => x.at - y.at);
        survivor.lastPublishedAt = Math.max(survivor.lastPublishedAt, source.lastPublishedAt);
        for (const x of source.articles) storyOf.set(x.i, survivor);
        source.open = false; source.absorbed = true; merges++;
      }
    }
  };

  for (const a of input) {
    while (job + POLICY.mergeEvery <= a.at) { job += POLICY.mergeEvery; runJob(job); }
    const hits = new Map();
    for (const x of nearest(x => cosine[a.i][x.i], a.at - POLICY.candidateWindow)) {
      const s = storyOf.get(x.i);
      if (s.open && s.articles.length < POLICY.maxArticles) hits.set(s, [...(hits.get(s) ?? []), x]);
    }
    let best = null, bestScore = -1;
    for (const [s, found] of hits) {
      let score = Math.max(...s.articles.slice(-POLICY.recent).concat(found).map(x => cosine[a.i][x.i]));
      if (rule === 'centroid') score = Math.max(score, pairSum([a], s.articles) / Math.sqrt(s.self));
      if (score > bestScore) { best = s; bestScore = score; }
    }
    const attach = bestScore >= POLICY.high || (bestScore >= POLICY.low && (a.judged ?? attachUnjudged));
    if (!attach) { best = { articles: [], self: 0, openedAt: a.at, lastPublishedAt: 0, open: true }; stories.push(best); }
    best.self += 2 * pairSum([a], best.articles) + cosine[a.i][a.i];
    best.articles.push(a); best.lastPublishedAt = Math.max(best.lastPublishedAt, a.publishedAt);
    storyOf.set(a.i, best); indexed.push(a);
  }
  return { stories: stories.filter(s => !s.absorbed), storyOf, merges };
}

function measure(input, { stories, storyOf, merges }) {
  let far = 0, inStory = 0;
  for (const { articles: list } of stories) for (let x = 0; x < list.length; x++) for (let y = x + 1; y < list.length; y++) {
    inStory++; if (cosine[list[x].i][list[y].i] < POLICY.low) far++;
  }
  let near = 0, together = 0, ratioSum = 0, withNear = 0;
  for (const a of input) {
    let mine = 0, same = 0;
    for (const b of input) if (a !== b && cosine[a.i][b.i] >= POLICY.high) { mine++; if (storyOf.get(a.i) === storyOf.get(b.i)) same++; }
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

const half = articles.length >> 1, third = Math.ceil(articles.length / 3);
const samples = {
  '전체': articles,
  '필터한 기사': articles.filter(a => a.collectedAt - a.publishedAt <= 48 * HOUR && !a.press),
  '먼저 들어온 절반': articles.slice(0, half),
  '나중에 들어온 절반': articles.slice(half),
  '3등분의 1': articles.slice(0, third),
  '3등분의 2': articles.slice(third, 2 * third),
  '3등분의 3': articles.slice(2 * third),
};
const f = n => n.toFixed(1), signed = n => (n > 0 ? '+' : '') + n.toFixed(1);
console.log('| 자료 | 판정 없는 기사 | 기사 | story | 병합 | 가장 큰 story | 먼 쌍 % | 먼 쌍의 비 | 가까운 쌍 %(쌍) | 차이 %p | 가까운 쌍 %(기사) | 차이 %p | 요약 | 증가 % | 기사 1건 요약 |');
console.log('|' + ' --- |'.repeat(15));
for (const [name, input] of Object.entries(samples)) for (const attachUnjudged of [false, true]) {
  const [a, b] = ['centroid', 'pair'].map(rule => measure(input, assemble(input, rule, attachUnjudged)));
  console.log('| ' + [name, attachUnjudged ? '붙임' : '붙이지 않음', input.length, `${a.story} -> ${b.story}`, `${a.merges} -> ${b.merges}`, `${a.largest} -> ${b.largest}`,
    `${f(a.far)} -> ${f(b.far)}`, (b.far / a.far).toFixed(2), `${f(a.nearByPair)} -> ${f(b.nearByPair)}`, signed(b.nearByPair - a.nearByPair),
    `${f(a.nearByArticle)} -> ${f(b.nearByArticle)}`, signed(b.nearByArticle - a.nearByArticle), `${a.summaries} -> ${b.summaries}`,
    signed(100 * (b.summaries / a.summaries - 1)), `${a.single} -> ${b.single}`].join(' | ') + ' |');
}

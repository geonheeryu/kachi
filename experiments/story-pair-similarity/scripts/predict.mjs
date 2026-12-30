// 새 규칙으로 기동한 결과의 예측 범위. 판정기의 결과가 새 규칙의 상태에서 저장된 기사에만 있다고 보고 다른 규칙을 재현한다.
// 실행: node predict.mjs <compare.mjs와 같은 인자>
import { MINUTE, NEW, OLD, RULES, UNJUDGED, articles, assemble, f, measure, samples, signed } from './replay.mjs';
import { table } from './table.mjs';

const MERGE_ONLY = RULES['병합만 기사 쌍 평균'];
const range = (values, format) => `${format(Math.min(...values))}~${format(Math.max(...values))}`;
const rows = [];
for (const [name, input] of Object.entries(samples)) for (const delay of name === '전체' ? [0, 3, 5, 7] : [0]) for (const [attached] of UNJUDGED) {
  const run = assemble(input, NEW, attached, { delay: delay * MINUTE });
  const stored = {
    delay: delay * MINUTE,
    judged: articles.map(a => run.zone.get(a.i)?.attach), chosen: articles.map(a => run.zone.get(a.i)?.chosen),
  };
  const real = measure(input, run);
  for (const [attachUnjudged, label] of UNJUDGED) {
    const [old, mergeOnly] = [OLD, MERGE_ONLY].map(rule => measure(input, assemble(input, rule, attachUnjudged, stored)));
    rows.push({ name, delay, attached, label, story: `${old.story} -> ${real.story}`, ratio: real.far / old.far, mergeOnly: real.far / mergeOnly.far,
      byPair: real.nearByPair - old.nearByPair, byArticle: real.nearByArticle - old.nearByArticle, summaries: 100 * (real.summaries / old.summaries - 1) });
  }
}

console.log('# 새 규칙으로 기동한 결과의 예측 범위\n');
const fixed = n => n.toFixed(2);
const COLUMNS = ['먼 쌍의 비', '병합만 바꾼 안과의 먼 쌍의 비', '가까운 쌍(쌍)의 차이 %p', '가까운 쌍(기사)의 차이 %p', '요약의 증가 %'];
const later = '첫 1시간 뒤의 기사';
table('범위', ['자료', '판정 없는 기사', ...COLUMNS], [['첫 1시간 뒤의 기사를 뺀 넷', r => r.name !== later], [later, r => r.name === later]].flatMap(([name, wanted]) =>
  UNJUDGED.map(([, label]) => {
    const of = key => rows.filter(r => wanted(r) && r.label === label).map(r => r[key]);
    return [name, label, range(of('ratio'), fixed), range(of('mergeOnly'), fixed), range(of('byPair'), signed), range(of('byArticle'), signed), range(of('summaries'), signed)];
  })));
table('계산한 값', ['자료', '늦춘 시간', '새 규칙에서 판정이 없던 기사', '판정 없는 기사', 'story', ...COLUMNS], rows.map(r =>
  [r.name, `${r.delay}분`, UNJUDGED[+r.attached][1], r.label, r.story, fixed(r.ratio), fixed(r.mergeOnly), signed(r.byPair), signed(r.byArticle), signed(r.summaries)]));

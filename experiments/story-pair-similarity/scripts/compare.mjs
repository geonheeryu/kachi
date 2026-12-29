// 저장된 기사로 두 규칙과 비교한 안을 다시 조립하고, 저장된 story의 값을 같은 정의로 계산한다.
// 실행: node compare.mjs <dump.js의 출력> <기동마다 첫 병합 틱의 시각, 쉼표로 구분> <틱 간격(밀리초)> <앱을 멈춘 시각>
import { HIGH, LOW, MINUTE, NEW, OLD, RULES, UNJUDGED, actual, articles, assemble, cosine, f, measure, samples, signed, splitOne } from './replay.mjs';
import { table } from './table.mjs';

if (actual.wrong) throw new Error(`기사 수가 저장된 값과 다른 story ${actual.wrong}개. 분리된 story가 있으면 저장된 story를 다시 만들 수 없음`);
const cells = m => [m.story, m.merges, m.largest, f(m.far), f(m.nearByPair), f(m.nearByArticle), m.summaries, m.single];
const COLUMNS = ['story', '병합', '가장 큰 story', '먼 쌍 %', '가까운 쌍 %(쌍)', '가까운 쌍 %(기사)', '요약', '기사 1건 요약'];
console.log('# 저장된 기사로 비교한 결과\n');
table('저장된 story', ['기사', ...COLUMNS], [[articles.length, ...cells(measure(articles, actual))]]);
table('저장된 병합의 기사 쌍 평균 코사인', ['병합', '0.70 이상', '0.60 이상 0.70 미만', '0.60 미만', '최소', '최대', '기사 수가 저장된 값과 다른 story'], [[
  actual.means.length, actual.means.filter(m => m >= HIGH).length, actual.means.filter(m => m >= LOW && m < HIGH).length,
  actual.means.filter(m => m < LOW).length, Math.min(...actual.means).toFixed(2), Math.max(...actual.means).toFixed(2), actual.wrong]]);

table('두 규칙', ['자료', '판정 없는 기사', '기사', 'story', '병합', '가장 큰 story', '먼 쌍 %', '먼 쌍의 비', '가까운 쌍 %(쌍)', '차이 %p',
  '가까운 쌍 %(기사)', '차이 %p', '요약', '증가 %', '기사 1건 요약'],
Object.entries(samples).flatMap(([name, input]) => UNJUDGED.map(([attachUnjudged, label]) => {
  const [a, b] = [OLD, NEW].map(rule => measure(input, assemble(input, rule, attachUnjudged)));
  return [name, label, input.length, `${a.story} -> ${b.story}`, `${a.merges} -> ${b.merges}`, `${a.largest} -> ${b.largest}`,
    `${f(a.far)} -> ${f(b.far)}`, (b.far / a.far).toFixed(2), `${f(a.nearByPair)} -> ${f(b.nearByPair)}`, signed(b.nearByPair - a.nearByPair),
    `${f(a.nearByArticle)} -> ${f(b.nearByArticle)}`, signed(b.nearByArticle - a.nearByArticle), `${a.summaries} -> ${b.summaries}`,
    signed(100 * (b.summaries / a.summaries - 1)), `${a.single} -> ${b.single}`];
})));

const later = samples['첫 1시간 뒤의 기사'];
table('첫 1시간 뒤의 기사', ['규칙', '판정 없는 기사', ...COLUMNS], ['ADR 033의 규칙', '병합만 기사 쌍 평균', '고른 안'].flatMap(name =>
  UNJUDGED.map(([attachUnjudged, label]) => [name, label, ...cells(measure(later, assemble(later, RULES[name], attachUnjudged)))])));

// 같은 story에 든 기사 쌍의 집합 둘에서, 합집합 가운데 양쪽에 모두 있는 쌍의 비율
const agreement = (x, y) => {
  let both = 0, either = 0;
  for (const a of articles) for (let j = 0; j < a.i; j++) {
    const inX = x.storyOf.get(a.i) === x.storyOf.get(j), inY = y.storyOf.get(a.i) === y.storyOf.get(j);
    if (inX && inY) both++;
    if (inX || inY) either++;
  }
  return 100 * both / either;
};
const stored = measure(articles, actual);
table('저장된 story와 재현의 비교(전체)', ['재현한 규칙', '판정 없는 기사', '같은 story인 쌍의 일치 %', 'story', 'story의 차이 %', '먼 쌍의 차이 %p', '먼 쌍의 비',
  '가까운 쌍(쌍)의 차이 %p', '가까운 쌍(기사)의 차이 %p', '요약의 증가 %'], ['ADR 033의 규칙', '병합만 기사 쌍 평균', '고른 안'].flatMap(name => UNJUDGED.map(([attachUnjudged, label]) => {
  const result = assemble(articles, RULES[name], attachUnjudged), m = measure(articles, result);
  return [name, label, f(agreement(actual, result)), `${m.story} -> ${stored.story}`, signed(100 * (stored.story / m.story - 1)), signed(stored.far - m.far),
    (stored.far / m.far).toFixed(2), signed(stored.nearByPair - m.nearByPair), signed(stored.nearByArticle - m.nearByArticle), signed(100 * (stored.summaries / m.summaries - 1))];
})));

table('병합 틱의 시각에 따른 값(전체)', ['늦춘 시간', '판정 없는 기사', 'story', '병합', '가장 큰 story', '먼 쌍 %', '먼 쌍의 비',
  '가까운 쌍 %(쌍)', '차이 %p', '가까운 쌍 %(기사)', '차이 %p', '요약', '증가 %'],
Array.from({ length: 10 }, (_, n) => n).flatMap(n => UNJUDGED.map(([attachUnjudged, label]) => {
  const [a, b] = [OLD, NEW].map(rule => measure(articles, assemble(articles, rule, attachUnjudged, { delay: n * MINUTE })));
  return [`${n}분`, label, `${a.story} -> ${b.story}`, `${a.merges} -> ${b.merges}`, `${a.largest} -> ${b.largest}`, `${f(a.far)} -> ${f(b.far)}`,
    (b.far / a.far).toFixed(2), `${f(a.nearByPair)} -> ${f(b.nearByPair)}`, signed(b.nearByPair - a.nearByPair),
    `${f(a.nearByArticle)} -> ${f(b.nearByArticle)}`, signed(b.nearByArticle - a.nearByArticle), `${a.summaries} -> ${b.summaries}`,
    signed(100 * (b.summaries / a.summaries - 1))];
})));

table('비교한 안(전체)', ['안', '판정 없는 기사', ...COLUMNS],
  Object.entries({ ...RULES, 'ADR 033의 규칙, 병합 기준값 0.80': { ...OLD, mergeAt: 0.8 } })
    .flatMap(([name, rule]) => UNJUDGED.map(([attachUnjudged, label]) => [name, label, ...cells(measure(articles, assemble(articles, rule, attachUnjudged)))])));

table('고른 안의 병합 기준값(필터한 기사, 붙이지 않음)', ['기준값', ...COLUMNS, '0.60 이상 0.65 미만으로 합쳐진 쌍'],
  [0.7, 0.65, 0.6].map(mergeAt => {
    const result = assemble(samples['필터한 기사'], { ...NEW, mergeAt }, false);
    return [mergeAt.toFixed(2), ...cells(measure(samples['필터한 기사'], result)), result.closenesses.filter(value => value < 0.65).length];
  }));

const farOf = s => {
  let far = 0;
  for (const x of s.articles) for (const y of s.articles) if (x.i < y.i && cosine[x.i][y.i] < LOW) far++;
  return 100 * far / (s.articles.length * (s.articles.length - 1) / 2);
};
const chosen = assemble(articles, NEW, false);
table('기사가 많은 story', ['결과', '순위', '기사', '먼 쌍 %', '사진 설명 기사'],
  [['저장된 story', actual], ['고른 안(전체, 붙이지 않음)', chosen]].flatMap(([name, { stories }]) =>
    [...stories].sort((x, y) => y.articles.length - x.articles.length).slice(0, 5)
      .map((s, n) => [name, n + 1, s.articles.length, f(farOf(s)), s.articles.filter(a => a.press).length])));

const split = splitOne(chosen);
table('기사 한 건을 떼는 분리 요청의 거절(고른 안, 전체, 붙이지 않음)', ['경우', 'centroid 코사인', '기사 쌍 평균 코사인'], [
  [`전체 ${split.all}`, split.byCentroid, split.byPair], [`나머지와의 평균이 0.60 미만인 ${split.far}`, split.farByCentroid, 0]]);

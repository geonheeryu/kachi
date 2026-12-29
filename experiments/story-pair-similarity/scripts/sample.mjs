// 한 규칙에서는 한 story이고 새 규칙에서는 다른 story인 기사 쌍의 제목 표본. 분류할 pairs.txt와 집계할 때 쓸 key.json을 만든다.
// 실행: node sample.mjs <compare.mjs와 같은 인자> <dump-titles.js의 출력> <출력 폴더> <난수의 시작값> <기동한 규칙: ADR 번호 033이나 073> [<비교할 규칙의 이름, 없으면 ADR 033의 규칙>]
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { HIGH, NEW, OLD, REST, RULES, actual, articles, assemble, cosine } from './replay.mjs';

const [titleFile, folder, start, ran, compared = 'ADR 033의 규칙'] = REST;
if (!['033', '073'].includes(ran) || !RULES[compared]) throw new Error('기동한 규칙이나 비교할 규칙을 알 수 없습니다');
const titles = readFileSync(titleFile, 'utf8').trim().split('\n').map(line => JSON.parse(line)[0]);
if (titles.length !== articles.length) throw new Error(`제목 ${titles.length}건, 기사 ${articles.length}건`);

const CLOSE = 0.95, WANTED = { near: 40, far: 40, random: 20, close: 20 };
let seed = Number(start);
if (!Number.isInteger(seed) || seed < 1 || seed >= 2147483647) throw new Error('난수의 시작값은 1 이상 2147483647 미만의 정수입니다');
const random = () => { seed = seed * 48271 % 2147483647; return seed / 2147483647; };
const shuffled = list => {
  const copy = [...list];
  for (let i = copy.length - 1; i > 0; i--) { const j = Math.floor(random() * (i + 1)); [copy[i], copy[j]] = [copy[j], copy[i]]; }
  return copy;
};

// 기동한 규칙의 story는 재현하지 않고 저장된 것을 씀
const joined = ran === '033' && RULES[compared] === OLD ? actual : assemble(articles, RULES[compared], false);
const apart = ran === '073' ? actual : assemble(articles, NEW, false);
const parted = articles.map(a => articles.filter(b => a !== b && joined.storyOf.get(a.i) === joined.storyOf.get(b.i) && apart.storyOf.get(a.i) !== apart.storyOf.get(b.i)));
const affected = articles.filter(a => parted[a.i].length);
const near = (a, b) => cosine[a.i][b.i] >= HIGH;
const nearShareOf = partners => {
  const shares = partners.filter(list => list.length).map(list => list.filter(([a, b]) => near(a, b)).length / list.length);
  return shares.reduce((sum, share) => sum + share, 0) / shares.length;
};
const pairsOf = partners => articles.map(a => partners(a).map(b => [a, b]));
const nearShare = nearShareOf(pairsOf(a => parted[a.i]));
// story를 기사마다 하나씩 모두 쪼갠 경우의 비율
const splitNearShare = nearShareOf(pairsOf(a => articles.filter(b => a !== b && joined.storyOf.get(a.i) === joined.storyOf.get(b.i))));

// 기사를 먼저 고르고 그 기사의 상대를 고름(큰 story 하나가 표본을 채우지 않게 함)
const used = new Set();
const sample = (count, partnersOf) => {
  const pairs = [];
  for (const a of shuffled(articles)) {
    if (pairs.length === count) break;
    if (used.has(a.i)) continue;
    const b = shuffled(partnersOf(a)).find(x => !used.has(x.i) && titles[x.i] !== titles[a.i]);
    if (!b) continue;
    used.add(a.i); used.add(b.i); pairs.push([a, b]);
  }
  return pairs;
};
const groups = {
  near: sample(WANTED.near, a => parted[a.i].filter(b => near(a, b))),
  far: sample(WANTED.far, a => parted[a.i].filter(b => !near(a, b))),
  random: sample(WANTED.random, a => articles.filter(b => b !== a)),
  // 같은 보도를 옮긴 쌍(1차의 표본에는 없었음)
  ...(ran === '073' && { close: sample(WANTED.close, a => a.press ? [] : articles.filter(b => b !== a && !b.press && cosine[a.i][b.i] >= CLOSE)) }),
};
for (const [group, pairs] of Object.entries(groups)) if (pairs.length < WANTED[group]) console.error(`${group}: ${WANTED[group]}쌍 가운데 ${pairs.length}쌍만 뽑음`);
const mixed = shuffled(Object.entries(groups).flatMap(([group, pairs]) => pairs.map(pair => [group, shuffled(pair)])));
mkdirSync(folder, { recursive: true });
writeFileSync(`${folder}/pairs.txt`, mixed.map(([, [a, b]], n) => `[${n + 1}]\n가: ${titles[a.i]}\n나: ${titles[b.i]}`).join('\n\n'));
writeFileSync(`${folder}/key.json`, JSON.stringify({ nearShare, splitNearShare, partedPairs: parted.flat().length / 2, affected: affected.length, groups: mixed.map(([group]) => group) }));

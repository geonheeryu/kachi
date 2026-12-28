// 두 분류자의 답("번호 same|diff|unknown" 줄)을 key.json과 맞춘 집계.
// 실행: node tally.mjs <sample.mjs의 출력 폴더> <답 파일> <답 파일>
import { readFileSync } from 'node:fs';
import { table } from './table.mjs';

const [folder, ...files] = process.argv.slice(2);
const key = JSON.parse(readFileSync(`${folder}/key.json`, 'utf8'));
const [first, second] = files.map(file => readFileSync(file, 'utf8').trim().split('\n').map((line, n) => {
  const [number, answer] = line.trim().split(/\s+/);
  if (Number(number) !== n + 1 || !['same', 'diff', 'unknown'].includes(answer)) throw new Error(`${file} ${n + 1}번째 줄: ${line}`);
  return answer;
}));
if (first.length !== key.groups.length || second.length !== key.groups.length) throw new Error('답의 수가 쌍의 수와 다릅니다');

const NAMES = { near: '갈라지는 쌍, 0.70 이상', far: '갈라지는 쌍, 0.70 미만', random: '무작위', close: '코사인 0.95 이상' };
const count = (group, wanted) => key.groups.filter((g, n) => g === group && wanted(first[n], second[n])).length;
const both = answer => (a, b) => a === answer && b === answer;
if (!key.groups.includes('far')) throw new Error('0.70 미만으로 갈라지는 쌍이 없습니다');
const groups = Object.keys(NAMES).filter(group => group === 'near' || key.groups.includes(group)).map(group => ({ group, size: count(group, () => true), same: count(group, both('same')), diff: count(group, both('diff')) }));
if (!groups.some(g => g.group === 'far' && g.same + g.diff > 0)) throw new Error('0.70 미만으로 갈라지는 쌍에 두 답이 같은 쌍이 없습니다');
const weighted = (weight, [near, far]) => weight * near + (1 - weight) * far;
// 답이 같은 쌍이 없으면 모두 같은 사건으로 센 값(비에는 가장 불리하고, 배수는 LIFT_PAIRS가 막음)
const sameShare = g => g.same + g.diff ? g.same / (g.same + g.diff) : 1;
const shareOf = same => weighted(key.nearShare, groups.map(same));
const ratio = share => share === 0 ? '같은 사건 없음' : ((1 - share) / share).toFixed(1);

table('제목 분류', ['쌍', '수', '둘 다 같은 사건', '둘 다 다른 사건', '나머지'], groups.map(g => [NAMES[g.group], g.size, g.same, g.diff, g.size - g.same - g.diff]));
table('갈라지는 쌍의 다른 사건 / 같은 사건', ['갈라지는 쌍', '0.70 이상의 비율 %', '답이 같은 쌍으로 구한 비', '나머지를 모두 같은 사건으로 센 비', '두 답이 같은 쌍'],
  [[key.partedPairs, (100 * key.nearShare).toFixed(1), ratio(shareOf(sameShare)), ratio(shareOf(g => g.size ? (g.size - g.diff) / g.size : 1)),
    `${first.filter((answer, n) => answer === second[n]).length} / ${first.length}`]]);

// 갈라지는 쌍의 비를, 같은 답의 비율로 구한 "story를 기사마다 하나씩 모두 쪼갠 경우"의 비로 나눈 배수
const oddsOf = share => (1 - share) / share;
const lift = shares => oddsOf(weighted(key.nearShare, shares)) / oddsOf(weighted(key.splitNearShare, shares));
let seed = 1;
const random = () => { seed = seed * 48271 % 2147483647; return seed / 2147483647; };
const redraw = ({ same, diff }) => {
  if (!(same + diff)) return 1;
  let hit = 0;
  for (let i = 0; i < same + diff; i++) if (random() < same / (same + diff)) hit++;
  return hit / (same + diff);
};
const parted = groups.slice(0, 2);
const shares = parted.map(sameShare);
const drawn = Array.from({ length: 2000 }, () => parted.map(redraw)).filter(pair => pair.some(share => share > 0));
const interval = value => {
  if (!drawn.length) return '구할 수 없음';
  const sorted = drawn.map(value).sort((a, b) => a - b);
  return [0.05, 0.95].map(q => sorted[Math.floor(q * sorted.length)].toFixed(1)).join('~');
};
const partedOdds = pair => oddsOf(weighted(key.nearShare, pair)), splitOdds = pair => oddsOf(weighted(key.splitNearShare, pair));
// 배수를 구하는 데 필요한 0.70 이상 구간의 쌍 수(두 답이 같은 쌍)
const LIFT_PAIRS = 20;
const liftable = parted[0].same + parted[0].diff >= LIFT_PAIRS;
table('모두 쪼갠 경우와의 비교(답이 같은 쌍)', ['값', '갈라지는 쌍', '모두 쪼갠 경우', '배수'], [
  ['비', partedOdds(shares).toFixed(1), ...(liftable ? [splitOdds(shares).toFixed(1), lift(shares).toFixed(1)] : ['구할 수 없음', '구할 수 없음'])],
  ['표본 오차(5~95%)', interval(partedOdds), ...(liftable ? [interval(splitOdds), interval(lift)] : ['구할 수 없음', '구할 수 없음'])]]);

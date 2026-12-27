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

const NAMES = { near: '갈라지는 쌍, 0.70 이상', far: '갈라지는 쌍, 0.70 미만', random: '무작위' };
const count = (group, wanted) => key.groups.filter((g, n) => g === group && wanted(first[n], second[n])).length;
const both = answer => (a, b) => a === answer && b === answer;
const groups = Object.keys(NAMES).map(group => ({ group, size: count(group, () => true), same: count(group, both('same')), diff: count(group, both('diff')) }));
const shareOf = same => {
  const [near, far] = groups.map(same);
  return key.nearShare * near + (1 - key.nearShare) * far;
};
const ratio = share => share === 0 ? '같은 사건 없음' : ((1 - share) / share).toFixed(1);

table('제목 분류', ['쌍', '수', '둘 다 같은 사건', '둘 다 다른 사건', '나머지'], groups.map(g => [NAMES[g.group], g.size, g.same, g.diff, g.size - g.same - g.diff]));
table('갈라지는 쌍의 다른 사건 / 같은 사건', ['갈라지는 쌍', '0.70 이상의 비율 %', '답이 같은 쌍으로 구한 비', '나머지를 모두 같은 사건으로 센 비', '두 답이 같은 쌍'],
  [[key.partedPairs, (100 * key.nearShare).toFixed(1), ratio(shareOf(g => g.same / (g.same + g.diff))), ratio(shareOf(g => (g.size - g.diff) / g.size)),
    `${first.filter((answer, n) => answer === second[n]).length} / ${first.length}`]]);

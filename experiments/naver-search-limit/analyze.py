"""articles.csv, unique.csv, google-new.csv, rounds.csv를 읽어 README의 표를 낸다.

기준 기사: 첫 회차 뒤에 발행됐고 마지막 회차보다 1시간 넘게 앞서 발행된 기사 가운데 최신순에 나온 것
"""
import csv, os, statistics

HERE = os.path.dirname(os.path.abspath(__file__))
read = lambda name: list(csv.DictReader(open(os.path.join(HERE, name))))
value = lambda text: float(text) if text else None
rounds, last = read('rounds.csv'), float(read('rounds.csv')[-1]['at'])
base = [{k: (v if k == 'keyword' else value(v)) for k, v in row.items()} for row in read('articles.csv')]
base = [row for row in base if 0 < row['published'] < last - 60]
for row in base:
    for pages in ('sim1', 'sim3'):
        both = [row[m] for m in (pages, 'google') if row[m] is not None]
        row[pages + '+google'] = min(both) if both else None
methods = [('관련도순 1쪽', 'sim1'), ('관련도순 3쪽', 'sim3'), ('관련도순 10쪽', 'sim10'), ('Google', 'google'), ('관련도순 1쪽 + Google', 'sim1+google'), ('관련도순 3쪽 + Google', 'sim3+google')]
keywords = sorted({row['keyword'] for row in base})
share = lambda rows, m: 100 * sum(row[m] is not None for row in rows) / len(rows)

print('회차 %d, %.0f분, 기준 기사 %d건, 최신순이 앞 회차와 겹치지 않은 횟수 %d' % (len(rounds), last, len(base), sum(int(r['gaps']) for r in rounds)))
for source in ('naver', 'google'):
    count = {}
    for r in rounds:
        for part in r[source].split('|'):
            status, n = part.split(':'); count[status] = count.get(status, 0) + int(n)
    print(source, count)
print('\n| 방식 | 담은 기사 | 합친 비율 | 키워드 평균 | 발행부터 처음 나오기까지 p50 / p90(분) |\n| --- | --- | --- | --- | --- |')
for label, m in methods:
    lag = sorted(row[m] - row['published'] for row in base if row[m] is not None)
    mean = statistics.mean(share([row for row in base if row['keyword'] == q], m) for q in keywords)
    print('| %s | %d | %.1f%% | %.1f%% | %s |' % (label, len(lag), share(base, m), mean, '%.0f / %.0f' % (statistics.median(lag), lag[int(len(lag) * .9)]) if lag else '-'))
print('\n| 키워드 | 기준 기사 | ' + ' | '.join(label for label, _ in methods) + ' |\n| --- | --- |' + ' --- |' * len(methods))
for q in keywords:
    rows = [row for row in base if row['keyword'] == q]
    print('| %s | %d | %s |' % (q, len(rows), ' | '.join('%.0f%%' % share(rows, m) for _, m in methods)))
unique = [{k: float(v) for k, v in row.items()} for row in read('unique.csv')]
unique = [row for row in unique if 0 < row['published'] < last - 60]
print('\n| 받는 방법(기사를 한 번만 셈) | 받은 새 기사 | 지금과 비교 |\n| --- | --- | --- |')
for label, picked in [('최신순 + Google', ('date', 'google')), ('관련도순 1쪽 + Google', ('sim1', 'google')), ('관련도순 10쪽 + Google', ('sim10', 'google')), ('최신순', ('date',)), ('관련도순 1쪽', ('sim1',)), ('관련도순 10쪽', ('sim10',))]:
    count = sum(any(row[m] for m in picked) for row in unique)
    print('| %s | %d | %.1f%% |' % (label, count, 100 * count / len(unique)))
new = sum(float(row['first']) > 0 for row in read('google-new.csv'))
print('\nGoogle의 새 제목 %d건(%.1f시간), 하루로 어림하면 %.0f건' % (new, last / 60, new * 1440 / last))

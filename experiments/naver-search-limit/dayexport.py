"""하루 되풀이의 원본에서 제목과 주소를 뺀 표를 만들고 README의 값을 낸다.

사용: python3 dayexport.py <dayrepeat.py의 원본 폴더> [when:1h만 모은 원본 폴더]
day-date.csv: 최신순에 나온 기사를 키워드와 발행 시각(한국, 시)마다 센 수와, 그 가운데 방식마다 담은 수
day-hour.csv: 기사를 제목으로 한 번만 세어 발행 시각과 제목에 키워드가 있는지(title)마다 방식별로 담은 수
day-requests.csv: 보낸 시각과 Google 검색 기간마다 요청 수, 429의 수, 새 제목 수
"""
import collections, csv, datetime as D, email.utils, glob, html, json, os, re, sys

HERE, HOUR, KST = os.path.dirname(os.path.abspath(__file__)), D.timedelta(hours=1), D.timezone(D.timedelta(hours=9))
ALIAS = {
    'TRUMP': r'트럼프|\btrump\b', 'NVIDIA': r'엔비디아|\bnvidia\b', 'SPACE-X': r'스페이스\s?(x|엑스)|\bspace-?x\b', 'TESLA': r'테슬라|\btesla\b',
    '이란': r'(?<![가-힣])이란(?=\s|[^\w\s]|산|군|제|과|에|의|이|은|을|발|측|전|핵|·)', '쿠바': r'(?<![가-힣])쿠바', '호르무즈': '호르무즈', '브렌트유': '브렌트', '국제유가': r'국제\s?유가',
}
clean = lambda s: html.unescape(re.sub(r'</?b>', '', s or ''))
norm = lambda s: re.sub(r'[\W_]+', '', s).lower()
label = lambda t: t.astimezone(KST).strftime('%m-%d %H')


def name(item):
    title, source = clean(item['title']), item.get('source')
    return title[:-len(' - ' + source)] if source and title.endswith(' - ' + source) else title


def load(folder):
    rounds = [json.load(open(path)) for path in sorted(glob.glob(folder + '/rounds/*.json'))]
    assert rounds, '원본이 없음: ' + folder + '/rounds'
    return [(D.datetime.fromisoformat(r['at']), r) for r in rounds]


def write(file, header, rows):
    with open(os.path.join(HERE, file), 'w', newline='') as f:
        csv.writer(f, lineterminator='\n').writerows([header, *rows])


def table(groups, columns):
    return [[*key, *(sum(c in found for found in groups[key]) for c in columns)] for key in sorted(groups)]


day = load(sys.argv[1])
hour = load(sys.argv[2]) if len(sys.argv) > 2 else day

# 1. 검색어에 붙인 날짜: 키워드와 주소로 센다
first, last = day[0][0], day[-1][0]
published, titles, reached, google = {}, {}, collections.defaultdict(set), set()
for at, r in day:
    for call in r['naver']:
        for item in call['items']:
            key = (call['q'], item['link']); reached[key].add(call['name'])
            if call['name'] == 'date':
                published.setdefault(key, email.utils.parsedate_to_datetime(item['pubDate'])); titles.setdefault(key, norm(clean(item['title'])))
    google |= {(call['q'], norm(name(item))) for call in r['google48'] for item in call['items']}
groups = collections.defaultdict(list)
for key, time in published.items():
    if first < time < last - HOUR:
        found = {'전체'} | reached[key] | ({'google'} if (key[0], titles[key]) in google else set())
        for method in ('없음', '오늘'):
            if found & {method, 'google'}:
                found.add(method + '+google')
        groups[(key[0], label(time))].append(found)
columns = ['전체', '없음', '오늘', '어제', 'google', '없음+google', '오늘+google']
write('day-date.csv', ['keyword', 'published', 'date', 'sim', 'sim_today', 'sim_yesterday', 'google', 'sim_or_google', 'sim_today_or_google'], table(groups, columns))
total = lambda c, q=None: sum(c in found for key, rows in groups.items() if q in (None, key[0]) for found in rows)
answers = [c['status'] for _, r in day for c in r['naver']]
print('날짜: 회차 %d, Naver 요청 %d 가운데 200이 %d,' % (len(day), len(answers), answers.count(200)), {c: total(c) for c in columns}, 'TRUMP', {c: total(c, 'TRUMP') for c in columns})

# 2. Google의 검색 기간: 제목으로 한 번만 센다
start, end = hour[0][0], hour[-1][0]
published, titles, keywords, reached = {}, {}, collections.defaultdict(set), collections.defaultdict(set)
near = [(at, r) for at, r in day if start - HOUR / 10 <= at <= end + HOUR / 10]
sources = [('now', c) for _, r in near for c in r['naver'] if c['name'] == 'date'] + [('sim', c) for _, r in near for c in r['naver'] if c['name'] == '없음']
sources += [('google48', c) for _, r in near for c in r['google48']] + [('google1', c) for _, r in hour for c in r['google1']]
for source, call in sources:
    for item in call['items']:
        key = norm(name(item))
        if key and item['pubDate']:
            time = email.utils.parsedate_to_datetime(item['pubDate'])
            published[key] = min(published.get(key, time), time)
            titles.setdefault(key, name(item)); keywords[key].add(call['q']); reached[key].add(source)
groups = collections.defaultdict(list)
for key, time in published.items():
    if start < time < end - HOUR:
        found = reached[key]
        found |= {c for c, parts in {'now+48': {'now', 'google48'}, 'sim+48': {'sim', 'google48'}, 'sim+1': {'sim', 'google1'}}.items() if found & parts}
        title = int(any(re.search(ALIAS[q], titles[key], re.I) for q in keywords[key]))
        groups[(label(time), title)].append(found)
columns = ['google48', 'google1', 'now+48', 'sim+48', 'sim+1']
write('day-hour.csv', ['published', 'title', 'google48', 'google1', 'date_or_google48', 'sim_or_google48', 'sim_or_google1'], table(groups, columns))
print('기간: 기준 기사 %d' % sum(map(len, groups.values())))
for wanted in ((0, 1), (1,)):
    print('기간: 제목에 키워드', wanted, {c: sum(c in found for key, rows in groups.items() if key[1] in wanted for found in rows) for c in columns})

# 3. 거절과 새 제목
counts, most = collections.defaultdict(lambda: [0, 0, 0]), {}
for window, rounds in ((48, [(at, r['google48']) for at, r in day]), (1, [(at, r['google1']) for at, r in hour])):
    seen, started, most[window] = set(), set(), []
    for at, calls in rounds:
        fresh, row = set(), counts[(window, label(at))]
        for call in calls:
            row[0] += 1; row[1] += call['status'] == 429
            if call['items']:  # 키워드가 처음 답을 받은 회차의 기사는 새 제목이 아님
                found = {norm(name(item)) for item in call['items']} - seen
                seen |= found; fresh |= found if call['q'] in started else set(); started.add(call['q'])
        row[2] += len(fresh); most[window].append(len(fresh))
    rows = [v for k, v in counts.items() if k[0] == window]
    print('when:%dh 요청 %d, 429 %d, 새 제목 %d(%.1f시간), 한 회차 최대 %d, 22건 넘은 회차 %d' % (window, *(sum(r[i] for r in rows) for i in range(3)), (rounds[-1][0] - rounds[0][0]) / HOUR, max(most[window]), sum(m > 22 for m in most[window])))
failed = [{c['q'] for c in r['google1'] if c['status'] != 200} for _, r in hour]
empty = [c['status'] == 200 and not c['items'] for _, r in hour for c in r['google1'] if c['q'] in ('이란', '쿠바', '국제유가')]
print('when:1h 회차 %d, 모두 200인 회차 %d, 거절된 뒤 다음 회차에도 거절 %d/%d, 이란·쿠바·국제유가가 200으로 0건 %d/%d' % (
    len(hour), failed.count(set()), sum(len(a & b) for a, b in zip(failed, failed[1:])), sum(map(len, failed[:-1])), sum(empty), len(empty)))
write('day-requests.csv', ['window_hours', 'requested', 'requests', 'rejected', 'new_titles'], [[*key, *counts[key]] for key in sorted(counts)])

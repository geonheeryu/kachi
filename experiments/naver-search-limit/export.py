"""되풀이 측정(rounds/*.json)과 제목 검색(titlequery-*.json)의 원본에서 제목과 주소를 뺀 표를 만든다.

사용: python3 export.py <원본 폴더>
articles.csv: 최신순에 한 번이라도 나온 기사마다 발행 시각과, 방식마다 처음 나온 시각(첫 회차부터 센 분, 나오지 않았으면 빈 값)
google-new.csv: Google에 처음 나온 제목마다 그 시각(키워드가 달라도 제목이 같으면 한 건)
unique.csv: 두 키워드에 걸린 기사를 한 번만 센 표. Naver는 주소, Google은 제목으로 구분하고, Google 기사는 최신순에 같은 제목이 없는 것만 싣는다. 방식의 열은 한 번이라도 나왔으면 1이다
rounds.csv: 회차의 시각, 상태 코드마다의 요청 수, 최신순 100건이 앞 회차와 겹치지 않은 키워드 수
title-search.csv: 제목 검색 한 번마다 받은 기사 수, 같은 제목을 찾은 방법(exact 또는 cut), 순위, 제목을 뺀 발췌문의 글자 수, 키워드 검색 10쪽에 있었는지
"""
import collections, csv, datetime as D, email.utils, glob, html, json, os, re, sys

SRC, HERE = sys.argv[1], os.path.dirname(os.path.abspath(__file__))


def norm(title, source=None):
    text = html.unescape(re.sub(r'</?b>', '', title or ''))
    if source and text.endswith(' - ' + source):
        text = text[:-len(' - ' + source)]
    return re.sub(r'[\W_]+', '', text).lower()


rounds = [json.load(open(path)) for path in sorted(glob.glob(SRC + '/rounds/*.json'))]
assert rounds, '원본이 없음: ' + SRC + '/rounds'
at = [D.datetime.fromisoformat(r['at']) for r in rounds]
minute = lambda t: round((t - at[0]).total_seconds() / 60, 1)
published, titles, seen, google, google_published = {}, {}, collections.defaultdict(dict), {}, {}
previous, summary = {}, []
for r, t in zip(rounds, at):
    gaps = 0
    for call in r['naver']:
        q, links = call['q'], [item['link'] for item in call['items']]
        if call['sort'] == 'date':
            if links:
                gaps += q in previous and not set(links) & previous[q]
                previous[q] = set(links)
            for item in call['items']:
                key = (q, item['link'])
                published.setdefault(key, email.utils.parsedate_to_datetime(item['pubDate']))
                titles.setdefault(key, norm(item['title']))
                seen['date'].setdefault(key, t)
        else:
            page = (call['start'] - 1) // 20 + 1
            for pages in (1, 3, 10):
                if page <= pages:
                    for link in links:
                        seen['sim%d' % pages].setdefault((q, link), t)
    for call in r['google']:
        for item in call['items']:
            title = norm(item['title'], item['source'])
            seen['google'].setdefault((call['q'], title), t)
            google.setdefault(title, t)
            google_published.setdefault(title, email.utils.parsedate_to_datetime(item['pubDate']))
    summary.append([minute(t), *('|'.join('%s:%d' % kv for kv in sorted(collections.Counter(c['status'] for c in r[s]).items())) for s in ('naver', 'google')), gaps])


def write(name, header, rows):
    with open(os.path.join(HERE, name), 'w', newline='') as f:
        csv.writer(f, lineterminator='\n').writerows([header, *rows])


first = lambda method, key: minute(seen[method][key]) if key in seen[method] else ''
write('articles.csv', ['keyword', 'published', 'date', 'sim1', 'sim3', 'sim10', 'google'],
      sorted(([key[0], minute(published[key]), first('date', key), first('sim1', key), first('sim3', key), first('sim10', key), first('google', (key[0], titles[key]))] for key in published), key=lambda row: (row[1], row[0])))
link_published = {link: (time, titles[(q, link)]) for (q, link), time in reversed(published.items())}
reached = {method: {link for _, link in seen[method]} for method in ('sim1', 'sim3', 'sim10')}
unique = [[minute(time), 1, *(int(link in reached[m]) for m in ('sim1', 'sim3', 'sim10')), int(title in google)] for link, (time, title) in link_published.items()]
date_titles = {title for _, title in link_published.values()}
unique += [[minute(time), 0, 0, 0, 0, 1] for title, time in google_published.items() if title not in date_titles]
write('unique.csv', ['published', 'date', 'sim1', 'sim3', 'sim10', 'google'], sorted(unique))
write('google-new.csv', ['first'], sorted([minute(t)] for t in google.values()))
write('rounds.csv', ['at', 'naver', 'google', 'gaps'], summary)
lookups = sorted(glob.glob(SRC + '/titlequery-*.json'))
if lookups:
    blank = lambda value: '' if value is None else value
    write('title-search.csv', ['keyword', 'returned', 'kind', 'rank', 'excerpt_chars', 'in_keyword_10_pages'],
          [[r['q'], r['returned'], blank(r['kind']), blank(r['rank']), blank(r['extra']), int(r['inSim'])] for r in json.load(open(lookups[0]))])

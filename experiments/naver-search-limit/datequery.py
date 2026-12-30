"""키워드에 날짜를 붙인 관련도순 검색이 24시간 안의 기사를 얼마나 담는지 한 번 잰다. 인자: env 파일, 저장소 밖의 원본 폴더, 붙일 날짜 둘"""
import sys, json, time, os, datetime as D, email.utils, urllib.request, urllib.parse, urllib.error, collections
env = {}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=', 'NAVER_CLIENT_SECRET=')):
        k, v = l.strip().split('=', 1); env[k] = v.strip('"\'')
KW = ["TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란", "쿠바", "호르무즈", "브렌트유", "국제유가"]
H = {'X-Naver-Client-Id': env['NAVER_CLIENT_ID'], 'X-Naver-Client-Secret': env['NAVER_CLIENT_SECRET']}
now = D.datetime.now(D.timezone.utc); st = collections.Counter()
def get(q, sort, disp, start):
    time.sleep(0.1)
    try:
        with urllib.request.urlopen(urllib.request.Request('https://openapi.naver.com/v1/search/news.json?' + urllib.parse.urlencode(dict(query=q, display=disp, start=start, sort=sort)), headers=H), timeout=10) as r:
            st[200] += 1; return [(i['link'], (now - email.utils.parsedate_to_datetime(i['pubDate'])).total_seconds() / 3600, i['title']) for i in json.load(r)['items']]
    except urllib.error.HTTPError as e:
        st[e.code] += 1; return []
sfx = {'없음': ''} | {s: ' ' + s for s in sys.argv[3:]}
out = {}
for q in KW:
    out[q] = {'date': get(q, 'date', 100, 1)}
    for n, s in sfx.items():
        out[q][n] = [get(q + s, 'sim', 20, 1 + 20 * p) for p in range(3)]
f = os.path.abspath(sys.argv[2]) + '/datequery-%s.json' % now.strftime('%m%dT%H%M')
json.dump(out, open(f, 'w'), ensure_ascii=False)
print(now.isoformat(timespec='minutes'), dict(st), f)
def cover(h, pick):
    b = [(q, l) for q in KW for l, a, _ in out[q]['date'] if a <= h]
    return '%d/%d' % (sum(l in pick(q) for q, l in b), len(b))
for n in sfx:
    al = [a for q in KW for p in out[q][n] for _, a, _ in p]
    print(n, '받은 %d건, 48h 안 %.0f%%, 24h 안 %.0f%%, 1h 안 %.0f%%' % (len(al), *[100 * sum(a <= h for a in al) / max(1, len(al)) for h in (48, 24, 1)]),
          '| 3쪽이 담은 24h', cover(24, lambda q: {x[0] for p in out[q][n] for x in p}), '1h', cover(1, lambda q: {x[0] for p in out[q][n] for x in p}))
mix = lambda q: {x[0] for n in sfx for x in out[q][n][0]}
print('각 1쪽을 합침 24h', cover(24, mix), '1h', cover(1, mix))
for q in KW:
    b = [l for l, a, _ in out[q]['date'] if a <= 24]
    print(q, len(b), {n: sum(l in {x[0] for p in out[q][n] for x in p} for l in b) for n in sfx}, '1쪽 합침', sum(l in mix(q) for l in b))

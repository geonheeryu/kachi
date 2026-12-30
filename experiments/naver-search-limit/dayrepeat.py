"""한 회차: 키워드 9개를 Naver 최신순 100건, 관련도순 20건(날짜 없음, 오늘, 어제), Google when:48h와 when:1h로 검색해 원본 폴더의 rounds/에 저장한다. 인자: env 파일, 저장소 밖의 원본 폴더"""
import collections, datetime as D, json, os, sys, time, urllib.error, urllib.parse, urllib.request
import xml.etree.ElementTree as E
OUT = os.path.abspath(sys.argv[2])
env = {}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=', 'NAVER_CLIENT_SECRET=')):
        k, v = l.strip().split('=', 1); env[k] = v.strip('"\'')
assert len(env) == 2, '키 없음'
KW = ["TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란", "쿠바", "호르무즈", "브렌트유", "국제유가"]
H = {'X-Naver-Client-Id': env['NAVER_CLIENT_ID'], 'X-Naver-Client-Secret': env['NAVER_CLIENT_SECRET']}
def fetch(url, headers, parse):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=15) as r:
            return r.status, parse(r.read())
    except urllib.error.HTTPError as e:
        return e.code, []
    except Exception as e:
        return type(e).__name__, []
naver = lambda b: [{k: i[k] for k in ('title', 'link', 'pubDate')} for i in json.loads(b)['items']]
google = lambda b: [{k: i.findtext(k) for k in ('title', 'source', 'pubDate')} for i in E.fromstring(b).iter('item')]
now = D.datetime.now(D.timezone(D.timedelta(hours=9)))
suffix = {'없음': '', '오늘': ' %d일' % now.day, '어제': ' %d일' % (now - D.timedelta(days=1)).day}
out = {'at': now.astimezone(D.timezone.utc).isoformat(timespec='seconds'), 'naver': [], 'google48': [], 'google1': []}
for q in KW:
    for name, sort, size, query in [('date', 'date', 100, q)] + [(n, 'sim', 20, q + s) for n, s in suffix.items()]:
        time.sleep(0.1)
        s, items = fetch('https://openapi.naver.com/v1/search/news.json?' + urllib.parse.urlencode(dict(query=query, display=size, start=1, sort=sort)), H, naver)
        out['naver'].append(dict(q=q, name=name, status=s, items=items))
for hours in (48, 1):
    for q in KW:
        time.sleep(1)
        s, items = fetch('https://news.google.com/rss/search?' + urllib.parse.urlencode(dict(q='%s when:%dh' % (q, hours), hl='ko', gl='KR', ceid='KR:ko')), {'User-Agent': 'Mozilla/5.0'}, google)
        out['google%d' % hours].append(dict(q=q, status=s, items=items))
os.makedirs(OUT + '/rounds', exist_ok=True)
json.dump(out, open(OUT + '/rounds/' + out['at'].replace(':', '')[:17] + '.json', 'w'), ensure_ascii=False)
print(out['at'], {s: dict(collections.Counter(str(c['status']) for c in out[s])) for s in ('naver', 'google48', 'google1')}, flush=True)

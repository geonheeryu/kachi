"""한 회차: 키워드 9개를 Naver 최신순 100건, 관련도순 20건씩 10쪽, Google when:48h로 검색해 원본 폴더의 rounds/에 저장한다. 인자: env 파일, 저장소 밖의 원본 폴더"""
import json, os, sys, time, urllib.parse, urllib.request, urllib.error, datetime as D
import xml.etree.ElementTree as E
OUT = os.path.abspath(sys.argv[2])
env = {}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=', 'NAVER_CLIENT_SECRET=')):
        k, v = l.strip().split('=', 1); env[k] = v.strip('"\'')
assert len(env) == 2, '키 없음'
KW = ["TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란", "쿠바", "호르무즈", "브렌트유", "국제유가"]
H = {'X-Naver-Client-Id': env['NAVER_CLIENT_ID'], 'X-Naver-Client-Secret': env['NAVER_CLIENT_SECRET']}
def fetch(url, headers):
    t = time.monotonic()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=10) as r:
            return r.status, r.read(), time.monotonic() - t
    except urllib.error.HTTPError as e:
        return e.code, b'', time.monotonic() - t
    except Exception as e:
        return type(e).__name__, b'', time.monotonic() - t
def paced(gap, last=[0.0]):
    w = last[0] + gap - time.monotonic()
    if w > 0: time.sleep(w)
    last[0] = time.monotonic()
out = {'at': D.datetime.now(D.timezone.utc).isoformat(timespec='seconds'), 'naver': [], 'google': []}
for q in KW:
    for sort, disp, start in [('date', 100, 1)] + [('sim', 20, 1 + 20 * p) for p in range(10)]:
        paced(0.1)
        s, b, ms = fetch('https://openapi.naver.com/v1/search/news.json?' + urllib.parse.urlencode(dict(query=q, display=disp, start=start, sort=sort)), H)
        items = [{k: i[k] for k in ('title', 'link', 'originallink', 'pubDate')} for i in json.loads(b)['items']] if s == 200 else []
        out['naver'].append(dict(q=q, sort=sort, start=start, status=s, sec=round(ms, 3), items=items))
for q in KW:
    paced(1.0)
    s, b, ms = fetch('https://news.google.com/rss/search?' + urllib.parse.urlencode(dict(q=q + ' when:48h', hl='ko', gl='KR', ceid='KR:ko')), {'User-Agent': 'Mozilla/5.0'})
    items = [{'title': i.findtext('title'), 'source': i.findtext('source'), 'pubDate': i.findtext('pubDate')} for i in E.fromstring(b).iter('item')] if s == 200 else []
    out['google'].append(dict(q=q, status=s, sec=round(ms, 3), items=items))
os.makedirs(OUT + '/rounds', exist_ok=True)
json.dump(out, open(OUT + '/rounds/' + out['at'].replace(':', '')[:17] + '.json', 'w'), ensure_ascii=False)
import collections
print(out['at'], 'naver', dict(collections.Counter(str(r['status']) for r in out['naver'])), 'google', dict(collections.Counter(str(r['status']) for r in out['google'])), 'google 건수', [len(r['items']) for r in out['google']], flush=True)

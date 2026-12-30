"""Google이 준 24시간 안의 기사를 제목으로 Naver에 검색해 같은 기사를 찾는 비율을 잰다. 인자: env 파일, 원본 폴더"""
import collections, datetime as D, email.utils, glob, html, json, os, random, re, sys, time, urllib.error, urllib.parse, urllib.request
HERE = os.path.abspath(sys.argv[2])
env = {}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=', 'NAVER_CLIENT_SECRET=')):
        k, v = l.strip().split('=', 1); env[k] = v.strip('"\'')
H = {'X-Naver-Client-Id': env['NAVER_CLIENT_ID'], 'X-Naver-Client-Secret': env['NAVER_CLIENT_SECRET']}
now = D.datetime.now(D.timezone.utc)
plain = lambda t: html.unescape(re.sub(r'</?b>', '', t or ''))
norm = lambda t: re.sub(r'[\W_]+', '', plain(t)).lower()
path = sorted(glob.glob(HERE + '/rounds/*.json'))[-1]
R = json.load(open(path)); rnd = random.Random(307); picked = []
for x in R['google']:
    s = {}
    for i in x['items']:
        t = plain(i['title']); suf = ' - ' + (i['source'] or '')
        t = t[:-len(suf)] if i['source'] and t.endswith(suf) else t
        if (now - email.utils.parsedate_to_datetime(i['pubDate'])).total_seconds() <= 86400 and norm(t): s[norm(t)] = (x['q'], t, i['source'])
    s = [s[k] for k in sorted(s)]; picked += rnd.sample(s, min(25, len(s)))
sim = collections.defaultdict(set)
for x in R['naver']:
    if x['sort'] == 'sim': sim[x['q']] |= {i['link'] for i in x['items']}
st = collections.Counter(); out = []
for q, t, src in picked:
    time.sleep(0.1); items = []
    try:
        with urllib.request.urlopen(urllib.request.Request('https://openapi.naver.com/v1/search/news.json?' + urllib.parse.urlencode(dict(query=t, display=20, start=1, sort='sim')), headers=H), timeout=10) as r:
            st[200] += 1; items = json.load(r)['items']
    except urllib.error.HTTPError as e: st[e.code] += 1
    n = norm(t); hit = kind = None
    for i in items:
        if norm(i['title']) == n: hit, kind = i, 'exact'; break
    if not hit:
        for i in items:
            m = norm(i['title'])
            if plain(i['title']).rstrip().endswith(('...', '…')) and len(m) >= 15 and n.startswith(m): hit, kind = i, 'cut'; break
    out.append(dict(q=q, title=t, source=src, returned=len(items), kind=kind, rank=items.index(hit) + 1 if hit else None, link=hit and hit['link'], extra=len(norm(hit['description']).replace(n, '')) if hit else None, inSim=bool(hit and hit['link'] in sim[q])))
json.dump(out, open(HERE + '/titlequery-%s.json' % now.strftime('%m%dT%H%M'), 'w'), ensure_ascii=False, indent=1)
f = [o for o in out if o['kind']]; pc = lambda a, b: '%d/%d %.1f%%' % (a, b, 100 * a / max(b, 1))
print(os.path.basename(path), dict(st), '뽑은', len(out))
print('19 찾음', pc(len(f), len(out)), '정확히', sum(o['kind'] == 'exact' for o in f), '줄인 제목', sum(o['kind'] == 'cut' for o in f))
print('20 발췌문 30자 이상', pc(sum(o['extra'] >= 30 for o in f), len(f))); print('21 10쪽에 없던 것', pc(sum(not o['inSim'] for o in f), len(f)))
print('순위 1위', pc(sum(o['rank'] == 1 for o in f), len(f)), '5위 안', pc(sum(o['rank'] <= 5 for o in f), len(f)))
for q in dict.fromkeys(o['q'] for o in out): print(q, pc(sum(bool(o['kind']) for o in out if o['q'] == q), sum(o['q'] == q for o in out)))
print('결과 0건인 검색', sum(o['returned'] == 0 for o in out)); print('못 찾은 출처', collections.Counter(o['source'] for o in out if not o['kind']).most_common(12))

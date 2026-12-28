"""키워드 9개를 최신순 100건과 관련도순 10쪽으로 한 번 검색해 새 기사가 관련도순에 든 수를 센다. 인자: env 파일, 저장소 밖의 원본 폴더"""
import json,os,sys,time,urllib.parse,urllib.request,datetime as D
from email.utils import parsedate_to_datetime as P
from concurrent.futures import ThreadPoolExecutor
env={}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=','NAVER_CLIENT_SECRET=')):
        k,v=l.strip().split('=',1); env[k]=v.strip('"\'')
assert len(env)==2,'키 없음'
KW=["TRUMP","NVIDIA","SPACE-X","TESLA","이란","쿠바","호르무즈","브렌트유","국제유가"]
def get(a):
    q,d,s,o,slot=a; time.sleep(slot/8)
    u='https://openapi.naver.com/v1/search/news.json?'+urllib.parse.urlencode(dict(query=q,display=d,start=s,sort=o))
    r=urllib.request.Request(u,headers={'X-Naver-Client-Id':env['NAVER_CLIENT_ID'],'X-Naver-Client-Secret':env['NAVER_CLIENT_SECRET']})
    try: return a,json.load(urllib.request.urlopen(r,timeout=10))['items']
    except Exception as e: return a,'오류 '+str(getattr(e,'code',type(e).__name__))
jobs=[(q,100,1,'date') for q in KW]+[(q,20,1+20*p,'sim') for q in KW for p in range(10)]
jobs=[j+(i,) for i,j in enumerate(jobs)]
now=D.datetime.now(D.timezone.utc)
with ThreadPoolExecutor(99) as ex: res=list(ex.map(get,jobs))
print('측정',now.astimezone().isoformat(timespec='seconds'),'오류',[(a[:4],r) for a,r in res if isinstance(r,str)][:5])
json.dump([(a[:4],r) for a,r in res],open(os.path.join(sys.argv[2],'run1.json'),'w'),ensure_ascii=False)
ok={a[:4]:r for a,r in res if not isinstance(r,str)}
age=lambda i:(now-P(i['pubDate'])).total_seconds()/3600
T={}
print('| 키워드 | 최신순 1시간 | 1/3/10쪽에 있음 | 최신순 48시간 | 1/3/10쪽에 있음 | 관련도순 1/3/10쪽의 48시간 안 |\n|---|---|---|---|---|---|')
def add(k,v): T[k]=T.get(k,0)+v
for q in KW:
    A=ok.get((q,100,1,'date'),[]); row=[]
    B={n:[i for p in range(n) for i in ok.get((q,20,1+20*p,'sim'),[])] for n in (1,3,10)}
    for h in (1,48):
        S={i['link'] for i in A if age(i)<=h}; add(('a',h),len(S))
        c=[len(S&{i['link'] for i in B[n]}) for n in B]
        for n,x in zip(B,c): add(('c',h,n),x)
        row+=[len(S),'/'.join(map(str,c))]
    f=[(sum(age(i)<=48 for i in B[n]),len(B[n])) for n in B]
    for n,(x,y) in zip(B,f): add(('f',n),x); add(('t',n),y)
    print('|',q,'|',' | '.join(map(str,row)),'|',' '.join(f'{x}/{y}' for x,y in f),'|')
for h in (1,48): print(h,'시간 합',T[('a',h)],{n:f"{T[('c',h,n)]} ({100*T[('c',h,n)]/max(1,T[('a',h)]):.0f}%)" for n in (1,3,10)})
print('관련도순 48시간 안',{n:f"{T[('f',n)]}/{T[('t',n)]} ({100*T[('f',n)]/max(1,T[('t',n)]):.0f}%)" for n in (1,3,10)})

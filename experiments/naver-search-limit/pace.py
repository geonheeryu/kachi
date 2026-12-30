"""관련도순 20건 요청 31번을 0.1초 간격으로, 이어서 쉬지 않고 보내 상태 코드를 센다. 인자: env 파일"""
import http.client,sys,time,urllib.parse,collections
env={}
for l in open(sys.argv[1]):
    if l.startswith(('NAVER_CLIENT_ID=','NAVER_CLIENT_SECRET=')):
        k,v=l.strip().split('=',1); env[k]=v.strip('"\'')
H={'X-Naver-Client-Id':env['NAVER_CLIENT_ID'],'X-Naver-Client-Secret':env['NAVER_CLIENT_SECRET']}
KW=["TRUMP","NVIDIA","SPACE-X","TESLA","이란","쿠바","호르무즈","브렌트유","국제유가"]
def run(name,gap):
    c=http.client.HTTPSConnection('openapi.naver.com',timeout=10); c.connect(); R=[]; t0=time.time(); body=''
    for i in range(31):
        w=t0+i*gap-time.time()
        if w>0: time.sleep(w)
        a=time.time(); c.request('GET','/v1/search/news.json?'+urllib.parse.urlencode(dict(query=KW[i%9],display=20,start=1+20*(i//9),sort='sim')),headers=H)
        r=c.getresponse(); b=r.read(); R.append((r.status,a-t0,time.time()-a))
        if r.status!=200 and not body: body=b.decode()[:200]
    n=collections.Counter(s for s,_,_ in R); ok=sorted(d for s,_,d in R if s==200)
    peak=max(sum(1 for _,x,_ in R if y<=x<y+1) for _,y,_ in R)
    print(name,dict(n),f'{time.time()-t0:.2f}초, 1초 창의 최대 요청 {peak}건, 성공 응답 가운데값 {ok[len(ok)//2]*1000:.0f}ms',f'첫 거절 {next((i+1 for i,x in enumerate(R) if x[0]!=200),None)}번째',body)
run('100ms 간격',0.1); time.sleep(5); run('쉬지 않고',0)

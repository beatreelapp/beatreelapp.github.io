import asyncio,shutil,subprocess,os,json,time,re,numpy as np,cv2
from TikTokApi import TikTokApi
TAGS=['chosoedit','choso','chosoedits','chosojjk','chosotrend','chosokamo','mangaedit','reverseedit','jjkedit','montagemalquimia','phonkedit','animeedit']
TERMS=['choso-edit','choso-trend-edit','choso-edit-song','choso-manga-edit','choso-capcut-edit','manga-edit','reverse-edit']
now=time.time();C={}
def add(d,w):
    s=d.get('stats') or {};v=str(d.get('id') or '')
    if not v:return
    m=d.get('music') or {};C.setdefault(v,dict(id=v,by=(d.get('author') or {}).get('uniqueId') if isinstance(d.get('author'),dict) else d.get('author'),desc=(d.get('desc') or '')[:140],likes=int(s.get('diggCount') or 0),views=int(s.get('playCount') or 0),t=int(d.get('createTime') or 0),dur=int((d.get('video') or {}).get('duration') or 0),song=m.get('title'),sid=m.get('id'),w=w))
async def ses(api):await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless'])
async def collect():
    for g in TAGS:
        for k in range(3):
            n=0
            try:
                async with TikTokApi() as api:
                    await ses(api)
                    async for v in api.hashtag(name=g).videos(count=90):add(v.as_dict,g);n+=1
            except Exception as e:
                if not n:print('tag',g,str(e)[:80]);await asyncio.sleep(4)
            if n:break
        print('tag',g,n,len(C),flush=True)
    links=set()
    try:
        async with TikTokApi() as api:
            await ses(api);pg=await api.sessions[0].page.context.new_page()
            for t in TERMS:
                try:
                    await pg.goto('https://www.tiktok.com/discover/'+t,wait_until='domcontentloaded',timeout=20000);await pg.wait_for_timeout(2500)
                    for _ in range(5):await pg.mouse.wheel(0,2500);await pg.wait_for_timeout(700)
                    h=await pg.eval_on_selector_all('a[href*="/video/"]','e=>e.map(x=>x.href)');links|={(x.split('?')[0],t) for x in h};print('discover',t,len(h),flush=True)
                except Exception as e:print('discover',t,str(e)[:80])
            for u,t in list(links)[:120]:
                i=u.split('/')[-1]
                if i in C:continue
                try:add(await api.video(url=u).info(),'d:'+t)
                except Exception:pass
    except Exception as e:print('disc',str(e)[:120])
asyncio.run(collect())
L=[x for x in C.values() if x['likes']>=3000 and 7<=x['dur']<=75 and now-x['t']<200*86400 and not re.search('tutorial|template|preset',x['desc'],re.I)]
pri=lambda x:(2 if re.search('choso',x['desc'],re.I) else 1 if x['w'] in('mangaedit','reverseedit','montagemalquimia') or x['w'].startswith('d:') else 0,x['likes'])
L.sort(key=pri,reverse=True);print('candidates',len(C),'kept',len(L),flush=True);L=L[:70]
async def dl(x):
    for k in range(3):
        try:
            async with TikTokApi() as api:
                await ses(api);v=api.video(url='https://www.tiktok.com/@%s/video/%s'%(x['by'],x['id']));await v.info();b=await v.bytes()
                if len(b)>20000:open(x['id']+'.mp4','wb').write(b);return True
        except Exception as e:err=str(e)[:60];await asyncio.sleep(2)
    return False
from beat_this.inference import File2Beats
f2b=File2Beats(checkpoint_path='small0',device='cpu',dbn=False)
def look(f):
    W,H=48,27;r=subprocess.run(['ffmpeg','-v','error','-i',f,'-vf','fps=30,scale=%d:%d'%(W,H),'-f','rawvideo','-pix_fmt','bgr24','-'],capture_output=True).stdout
    a=np.frombuffer(r,np.uint8).reshape(-1,H,W,3).astype(np.float32);n=len(a);g=a.mean(3);g=g[:,2:-2,4:-4].reshape(n,-1);z=g-g.mean(1,keepdims=True);z/=np.linalg.norm(z,axis=1,keepdims=True)+1e-3
    co=lambda i,j:float((z[i]*z[j]).sum());d=np.array([0]+[1-co(i,i-1) for i in range(1,n)]);md=np.array([0]+[np.abs(g[i]-g[i-1]).mean() for i in range(1,n)])
    cut=[i for i in range(1,n-1) if d[i]>.35 and md[i]>14 and d[i]>=d[i-1] and d[i]>=d[i+1]];cc=[]
    for i in cut:
        if not cc or i-cc[-1]>=3:cc.append(i)
    sat=(a.max(3)-a.min(3)).mean((1,2));tp=[]
    for i in range(8,n-8):
        s=min(co(i-k,i+k) for k in(3,5,7));mv=1-co(i-7,i)
        if s>.93 and mv>.04 and s-co(i-7,i)>.03:
            if not tp or i-tp[-1]>8:tp.append(i)
    e=[0]+cc+[n];fast=sum(1 for i in range(len(e)-1) if 3<=e[i+1]-e[i]<=7 and sat[e[i]:e[i+1]].mean()<14)
    return n/30,[round(i/30,3) for i in cc],[round(i/30,3) for i in tp],fast
from shazamio import Shazam
async def song(f):
    try:
        t=(await Shazam().recognize(f)).get('track') or {};return (t.get('title') or '')+' - '+(t.get('subtitle') or '') if t else ''
    except Exception as e:return ''
for x in L:
    try:
        if not asyncio.run(dl(x)):print('no video',x['id'],flush=True);continue
        f=x['id']+'.mp4';dur,cut,turn,fast=look(f);w=x['id']+'.wav';subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-ac','1','-ar','44100',w],check=True);b,dn=f2b(w);iv=np.diff(b);bpm=60/np.median(iv) if len(iv)>3 else 0
        act=[c for c in cut];mid=asyncio.run(song(w))
        near=lambda t:min([abs(t-q) for q in b]+[abs(t-(b[i]+b[i+1])/2) for i in range(len(b)-1)] or [9])
        on=np.mean([near(c)<.07 for c in cut]) if cut else 0
        r=dict(id=x['id'],by=x['by'],likes=x['likes'],views=x['views'],dur=round(dur,1),bpm=round(float(bpm)),cuts=len(cut),cps=round(len(cut)/dur,2),turns=len(turn),fastbw=fast,onbeat=round(float(on),2),song=mid or x['song'],desc=x['desc'][:70],cutt=cut[:60],turnt=turn[:30]);print('ROW',json.dumps(r,ensure_ascii=False),flush=True)
        os.remove(f);os.remove(w)
    except Exception as e:print('ERR',x['id'],str(e)[:120],flush=True)
